package game.play;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.util.List;
import java.util.UUID;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.RequestPostProcessor;

import game.engine.Design;
import game.engine.Engine;
import game.problem.Level;
import game.problem.Levels;
import game.search.Reviewer;
import jakarta.servlet.http.Cookie;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/** Real requests against real PostgreSQL. */
@SpringBootTest
@AutoConfigureMockMvc
class LevelApiTest {

	@Autowired
	private MockMvc web;

	@Autowired
	private JdbcClient db;

	@Autowired
	private JsonMapper json;

	@Autowired
	private Levels levels;

	@Autowired
	private Engine engine;

	@Autowired
	private Reviewer reviewer;

	private Level level;

	private String starting;

	private String better;

	@BeforeEach
	void clean() {
		db.sql("truncate daily_answer, casual_match, attempt, account, guest cascade").update();
		level = levels.find("solo-2").orElseThrow();
		starting = json.writeValueAsString(level.startingDesign());
		better = json.writeValueAsString(level.referenceDesigns().getLast().design());
	}

	private ResultActions send(String action, String body, Cookie... cookies) throws Exception {
		var request = post("/api/levels/solo-2/" + action).contentType(MediaType.APPLICATION_JSON).content(body);
		return web.perform(cookies.length == 0 ? request : request.cookie(cookies));
	}

	private int attempts() {
		return db.sql("select count(*) from attempt").query(Integer.class).single();
	}

	@Test
	void theListShowsTheLevelsThatExist() throws Exception {
		web.perform(get("/api/levels"))
			.andExpect(status().isOk())
			.andExpect(jsonPath("$.length()").value(levels.all().size()))
			.andExpect(jsonPath("$[0].id").value("solo-1"))
			.andExpect(jsonPath("$[1].id").value("solo-2"))
			.andExpect(jsonPath("$[0].bestScore").isEmpty());
		web.perform(get("/api/levels/solo-99")).andExpect(status().isNotFound());
	}

	@Test
	void aGuestCannotReachALevelThatNeedsAnAccount() throws Exception {
		web.perform(get("/api/levels"))
			.andExpect(jsonPath("$[4].locked").value(false))
			.andExpect(jsonPath("$[5].locked").value(true))
			.andExpect(jsonPath("$[5].chapter").value(2))
			.andExpect(jsonPath("$[10].locked").value(true))
			.andExpect(jsonPath("$[10].chapter").value(3));
		web.perform(get("/api/levels").with(SignedIn.as(UUID.randomUUID()))).andExpect(jsonPath("$[5].locked").value(false));
		for (Level each : levels.all()) {
			String design = json.writeValueAsString(each.referenceDesigns().getFirst().design());
			var allowed = each.needsAccount() ? status().isUnauthorized() : status().isOk();
			String path = "/api/levels/" + each.id();
			for (var request : List.of(get(path), post(path + "/test").contentType(MediaType.APPLICATION_JSON).content(design),
					post(path + "/submit").contentType(MediaType.APPLICATION_JSON).content(design))) {
				String answer = web.perform(request).andExpect(allowed).andReturn().getResponse().getContentAsString();
				if (each.needsAccount()) {
					assertThat(json.readTree(answer).propertyNames()).containsExactly("issues");
					assertThat(answer).contains("\"sign_in\"").doesNotContain(each.story().substring(0, 20), "timeline");
				}
			}
			web.perform(get(path + "/attempts/1/review")).andExpect(each.needsAccount() ? status().isUnauthorized() : status().isNotFound());
		}
		assertThat(attempts()).as("only the open levels were saved").isEqualTo(5);
	}

	@Test
	void hiddenPartsNeverAppearBeforeTheFinalTest() throws Exception {
		String view = web.perform(get("/api/levels/solo-2")).andReturn().getResponse().getContentAsString();
		String test = send("test", starting).andReturn().getResponse().getContentAsString();
		for (String body : new String[] { view, test }) {
			assertThat(body).doesNotContainIgnoringCase("hidden")
				.doesNotContain("failures", "KILL", "reference", "seed", "simplified", "lesson", "nickcraver", "DOWN",
						"review", "attempt", "bottleneck", "marks", "stronger",
						"\"failure\":true");
		}
		assertThat(json.readTree(view).get("flows")).hasSize(level.flows().size());
		assertThat(json.readTree(view).get("startingDesign").get("nodes")).hasSize(2);
	}

	@Test
	void noLevelGivesItsHiddenPartsAway() throws Exception {
		for (Level each : levels.all()) {
			RequestPostProcessor player = SignedIn.as(UUID.randomUUID());
			String view = web.perform(get("/api/levels/" + each.id()).with(player))
				.andExpect(status().isOk())
				.andReturn()
				.getResponse()
				.getContentAsString();
			String test = web.perform(post("/api/levels/" + each.id() + "/test").with(player)
				.contentType(MediaType.APPLICATION_JSON)
				.content(json.writeValueAsString(each.referenceDesigns().getFirst().design())))
				.andExpect(status().isOk())
				.andReturn()
				.getResponse()
				.getContentAsString();
			for (String body : new String[] { view, test }) {
				assertThat(body).as(each.id())
					.doesNotContainIgnoringCase("hidden")
					.doesNotContain("\"failures\"", "KILL", "SLOW", "referenceDesigns", "\"seed\"", "\"popular\"",
							"simplified", "\"lesson\"", each.source().url(), "\"score\"", "\"failure\":true", "\"review\"");
			}
			for (Level.Reference reference : each.referenceDesigns()) {
				assertThat(view).doesNotContain(reference.name());
			}
			assertThat(json.readTree(view).get("flows")).hasSize(each.flows().size());
		}
	}

	/** What the story tells anyway may be shown as a number. Nothing else about popular items is. */
	@Test
	void onlyWhatTheStoryTellsIsShownAboutChapterThree() throws Exception {
		RequestPostProcessor player = SignedIn.as(UUID.randomUUID());
		web.perform(get("/api/levels/solo-11").with(player)).andExpect(jsonPath("$.busiest.share").value(0.85))
			.andExpect(jsonPath("$.busiest.leavesEvery").value(6))
			.andExpect(jsonPath("$.move").isEmpty());
		web.perform(get("/api/levels/solo-13").with(player)).andExpect(jsonPath("$.busiest").isEmpty());
		web.perform(get("/api/levels/solo-15").with(player)).andExpect(jsonPath("$.move.records").value(40000));
		web.perform(get("/api/levels/solo-14").with(player)).andExpect(jsonPath("$.uniqueIds").value(true))
			.andExpect(jsonPath("$.failures").doesNotExist())
			.andExpect(jsonPath("$.referenceDesigns").doesNotExist());
		web.perform(get("/api/levels/solo-14")).andExpect(status().isUnauthorized());
		web.perform(get("/api/levels/solo-3")).andExpect(jsonPath("$.busiest").isEmpty());
	}

	@Test
	void onlyTheFinalTestIsReviewed() throws Exception {
		Level three = levels.find("solo-3").orElseThrow();
		String body = json.writeValueAsString(three.startingDesign());
		JsonNode test = json.readTree(web.perform(post("/api/levels/solo-3/test").contentType(MediaType.APPLICATION_JSON).content(body))
			.andExpect(status().isOk())
			.andReturn()
			.getResponse()
			.getContentAsString());
		assertThat(test.propertyNames()).containsExactlyInAnyOrder("overall", "timeline");
		var submitted = web.perform(post("/api/levels/solo-3/submit").contentType(MediaType.APPLICATION_JSON).content(body))
			.andExpect(status().isOk())
			.andReturn()
			.getResponse();
		JsonNode last = json.readTree(submitted.getContentAsString());
		assertThat(last.has("review")).as("nobody waits for it").isFalse();
		JsonNode review = review("solo-3", last.get("attempt").asLong(), submitted.getCookies());
		assertThat(review.get("bottleneck").get("components").get(0).asString()).isEqualTo("database-1");
		assertThat(review.get("marks")).hasSize(2);
		JsonNode best = review.get("best");
		assertThat(best.get("before").asInt()).isEqualTo(last.get("score").get("total").asInt());

		String suggested = json.writeValueAsString(best.get("change").get("design"));
		web.perform(post("/api/levels/solo-3/submit").contentType(MediaType.APPLICATION_JSON).content(suggested))
			.andExpect(status().isOk())
			.andExpect(jsonPath("$.score.total").value(best.get("after").asInt()));
	}

	private JsonNode review(String level, long attempt, Cookie... player) throws Exception {
		return json.readTree(web.perform(get("/api/levels/" + level + "/attempts/" + attempt + "/review").cookie(player))
			.andExpect(status().isOk())
			.andReturn()
			.getResponse()
			.getContentAsString());
	}

	private JsonNode expected(Design design) {
		return json.valueToTree(reviewer.review(design, level.complete(), level.seed(), engine.run(design, level.complete(), level.seed())));
	}

	@Test
	void eachReviewIsOfTheAttemptItWasAskedFor() throws Exception {
		Design weak = level.startingDesign();
		Design strong = level.referenceDesigns().getLast().design();
		assertThat(expected(weak)).isNotEqualTo(expected(strong));
		MockHttpServletResponse one = send("submit", starting).andReturn().getResponse();
		Cookie guest = one.getCookie("guest");
		long first = json.readTree(one.getContentAsString()).get("attempt").asLong();
		long second = json.readTree(send("submit", better, guest).andReturn().getResponse().getContentAsString()).get("attempt").asLong();
		assertThat(second).isNotEqualTo(first);

		assertThat(review("solo-2", second, guest)).isEqualTo(expected(strong));
		assertThat(review("solo-2", first, guest)).as("the older one, opened last").isEqualTo(expected(weak));
		assertThat(review("solo-2", second, guest)).as("and again").isEqualTo(expected(strong));
		assertThat(attempts()).as("looking saves nothing").isEqualTo(2);
	}

	@Test
	void anAttemptIsOnlyThereForItsPlayerAndItsLevel() throws Exception {
		MockHttpServletResponse own = send("submit", starting).andReturn().getResponse();
		long attempt = json.readTree(own.getContentAsString()).get("attempt").asLong();
		// Someone who submitted to the same level, which used to be enough.
		Cookie other = send("submit", better).andReturn().getResponse().getCookie("guest");
		for (Cookie player : List.of(other, new Cookie("guest", UUID.randomUUID().toString()), new Cookie("guest", "nonsense"))) {
			noAttempt("solo-2", attempt, player);
		}
		noAttempt("solo-3", attempt, own.getCookie("guest"));
		noAttempt("solo-2", attempt + 1000, own.getCookie("guest"));
		web.perform(get("/api/levels/solo-2/attempts/" + attempt + "/review")).andExpect(status().isNotFound());
		web.perform(post("/api/levels/solo-2/review").contentType(MediaType.APPLICATION_JSON).content(better).cookie(own.getCookie("guest")))
			.andExpect(status().is4xxClientError());
		review("solo-2", attempt, own.getCookie("guest"));
	}

	private void noAttempt(String level, long attempt, Cookie player) throws Exception {
		web.perform(get("/api/levels/" + level + "/attempts/" + attempt + "/review").cookie(player))
			.andExpect(status().isNotFound())
			.andExpect(jsonPath("$.issues[0].code").value("no_attempt"));
	}

	/** As every version since Phase 1 has saved them. */
	@Test
	void anAttemptFromBeforeHasAReviewToo() throws Exception {
		UUID guest = UUID.randomUUID();
		db.sql("insert into guest (id) values (?)").param(guest).update();
		long attempt = db.sql("insert into attempt (guest_id, level_id, design, score, stars) values (?, 'solo-2', ?::jsonb, 12, 0) returning id")
			.params(guest, starting)
			.query(Long.class)
			.single();
		assertThat(review("solo-2", attempt, new Cookie("guest", guest.toString()))).isEqualTo(expected(level.startingDesign()));
	}

	@Test
	void levelOneStartsWithAnEmptyBoardThatCannotRunYet() throws Exception {
		web.perform(get("/api/levels/solo-1"))
			.andExpect(status().isOk())
			.andExpect(jsonPath("$.startingDesign.nodes").isEmpty())
			.andExpect(jsonPath("$.offered.length()").value(2));
		for (String action : new String[] { "test", "submit" }) {
			web.perform(post("/api/levels/solo-1/" + action).contentType(MediaType.APPLICATION_JSON)
				.content("{\"nodes\":[],\"links\":[]}"))
				.andExpect(status().isUnprocessableContent())
				.andExpect(jsonPath("$.issues[0].code").value("empty"));
		}
		assertThat(attempts()).isZero();
	}

	@Test
	void theTestRunUsesOnlyKnownTraffic() throws Exception {
		JsonNode test = json.readTree(send("test", starting).andReturn().getResponse().getContentAsString());
		JsonNode last = json.readTree(send("submit", starting).andReturn().getResponse().getContentAsString());
		int surge = level.hiddenFlows().getFirst().from();
		assertThat(last.at("/timeline/" + surge + "/newRequests").asDouble())
			.isGreaterThan(test.at("/timeline/" + surge + "/newRequests").asDouble() + 300);
		assertThat(test.at("/overall/failureGoodShare").isNull()).isTrue();
		assertThat(test.has("score")).isFalse();
	}

	@Test
	void aTestRunIsNotSaved() throws Exception {
		send("test", starting).andExpect(status().isOk()).andExpect(jsonPath("$.timeline.length()").value(level.seconds()));
		assertThat(attempts()).isZero();
	}

	@Test
	void aSubmissionSavesTheScoreTheServerWorkedOut() throws Exception {
		int expected = engine.run(level.startingDesign(), level.complete(), level.seed()).score().total();
		send("submit", starting).andExpect(status().isOk())
			.andExpect(jsonPath("$.score.total").value(expected))
			.andExpect(jsonPath("$.score.stars").value(0))
			.andExpect(jsonPath("$.source.url").value(level.source().url()));
		assertThat(expected).isLessThan(50);
		assertThat(db.sql("select score from attempt").query(Integer.class).list()).containsExactly(expected);
		assertThat(db.sql("select design->'nodes'->0->>'type' from attempt").query(String.class).single())
			.isEqualTo("app-server");
	}

	@Test
	void theStrongerDesignEarns3StarsAndIsStillThereAfterAReload() throws Exception {
		MockHttpServletResponse first = send("submit", starting).andReturn().getResponse();
		assertThat(first.getHeader("Set-Cookie")).contains("guest=", "HttpOnly", "SameSite=Lax");
		Cookie guest = first.getCookie("guest");

		send("submit", better, guest).andExpect(status().isOk()).andExpect(jsonPath("$.score.stars").value(3));
		send("submit", starting, guest).andExpect(status().isOk());

		int best = engine.run(level.referenceDesigns().getLast().design(), level.complete(), level.seed()).score().total();
		web.perform(get("/api/levels").cookie(guest))
			.andExpect(jsonPath("$[1].bestScore").value(best))
			.andExpect(jsonPath("$[1].bestStars").value(3));
		web.perform(get("/api/levels/solo-2").cookie(guest)).andExpect(jsonPath("$.bestScore").value(best));
		assertThat(db.sql("select count(*) from guest").query(Integer.class).single()).isEqualTo(1);

		// Someone else sees nothing of it.
		web.perform(get("/api/levels").cookie(new Cookie("guest", UUID.randomUUID().toString())))
			.andExpect(jsonPath("$[1].bestScore").isEmpty());
	}

	@Test
	void manyPageLoadsDoNotUseUpTheDatabaseConnections() throws Exception {
		Cookie guest = send("submit", starting).andReturn().getResponse().getCookie("guest");
		for (int load = 0; load < 30; load++) {
			web.perform(get("/api/levels").cookie(guest)).andExpect(status().isOk());
			web.perform(get("/api/levels/solo-2").cookie(guest)).andExpect(status().isOk());
		}
	}

	@Test
	void aCookieWeDidNotIssueGetsAFreshGuest() throws Exception {
		for (String value : new String[] { "nonsense", UUID.randomUUID().toString() }) {
			Cookie issued = send("submit", starting, new Cookie("guest", value)).andExpect(status().isOk())
				.andReturn()
				.getResponse()
				.getCookie("guest");
			assertThat(issued.getValue()).isNotEqualTo(value);
		}
	}

	@Test
	void aScoreSentByTheBrowserIsRejected() throws Exception {
		send("submit", starting.replaceFirst("\\{", "{\"score\":100,")).andExpect(status().isBadRequest())
			.andExpect(jsonPath("$.issues[0].code").value("malformed"));
		send("submit", starting.replaceFirst("\"id\":", "\"stars\":3,\"id\":")).andExpect(status().isBadRequest());
		assertThat(attempts()).isZero();
	}

	@Test
	void badDesignsAreRejectedAndNotSaved() throws Exception {
		String overBudget = """
				{"nodes":[{"id":"lb","type":"load-balancer"},{"id":"db","type":"database"},{"id":"a","type":"app-server"},
				{"id":"b","type":"app-server"},{"id":"c","type":"app-server"},{"id":"d","type":"app-server"},
				{"id":"e","type":"app-server"}],"links":[{"from":"users","to":"lb"},{"from":"lb","to":"a"},
				{"from":"lb","to":"b"},{"from":"lb","to":"c"},{"from":"lb","to":"d"},{"from":"lb","to":"e"},
				{"from":"a","to":"db"},{"from":"b","to":"db"},{"from":"c","to":"db"},{"from":"d","to":"db"},
				{"from":"e","to":"db"}]}""";
		String unknown = starting.replace("\"type\":\"app-server\"", "\"type\":\"blockchain\"");
		String illegal = starting.replace("\"from\":\"users\",\"to\":\"app-server-1\"",
				"\"from\":\"users\",\"to\":\"database-1\"");

		String twoDatabases = """
				{"nodes":[{"id":"a","type":"app-server"},{"id":"db1","type":"database"},{"id":"db2","type":"database"}],
				"links":[{"from":"users","to":"a"},{"from":"a","to":"db1"},{"from":"a","to":"db2"}]}""";

		for (String action : new String[] { "test", "submit" }) {
			rejected(action, overBudget, "over_budget");
			rejected(action, unknown, "unknown_component");
			rejected(action, illegal, "illegal_link");
			rejected(action, twoDatabases, "too_many");
			rejected(action, "{\"nodes\":[],\"links\":[]}", "empty");
			rejected(action, "{}", "malformed");
			send(action, "not json").andExpect(status().isBadRequest());
		}
		assertThat(attempts()).isZero();
	}

	private void rejected(String action, String design, String code) throws Exception {
		send(action, design).andExpect(status().isUnprocessableContent())
			.andExpect(jsonPath("$.issues[0].code").value(code));
	}
}
