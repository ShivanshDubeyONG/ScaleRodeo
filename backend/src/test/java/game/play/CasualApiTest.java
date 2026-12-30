package game.play;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.stream.Collectors;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;

import game.engine.Balance;
import game.engine.Design;
import game.engine.Engine;
import game.engine.Result;
import game.problem.Cases;
import game.problem.Level;
import game.problem.Mode;
import jakarta.servlet.http.Cookie;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/** Whole matches as a guest, with real requests against real PostgreSQL. */
@SpringBootTest
@AutoConfigureMockMvc
class CasualApiTest {

	@Autowired
	private MockMvc web;

	@Autowired
	private JdbcClient db;

	@Autowired
	private JsonMapper json;

	@Autowired
	private Cases cases;

	@Autowired
	private Engine engine;

	@Autowired
	private Balance balance;

	@Autowired
	private Matches matches;

	@Autowired
	private QuickFire quickFire;

	private Cookie player;

	@BeforeEach
	void clean() {
		db.sql("truncate daily_answer, casual_match, attempt, account, guest cascade").update();
		player = null;
	}

	private ResultActions send(String path, String body, Cookie as) throws Exception {
		var request = post("/api/casual" + path).contentType(MediaType.APPLICATION_JSON).content(body);
		return web.perform(as == null ? request : request.cookie(as));
	}

	private JsonNode read(ResultActions answer) throws Exception {
		return json.readTree(answer.andExpect(status().isOk()).andReturn().getResponse().getContentAsString());
	}

	/** Starts a match as this player, who gets a cookie the first time. */
	private String start() throws Exception {
		ResultActions answer = send("", "{}", player);
		Cookie issued = answer.andReturn().getResponse().getCookie(Guests.COOKIE);
		player = issued == null ? player : issued;
		return read(answer).get("match").asString();
	}

	private String startBuilding() throws Exception {
		String id = start();
		db.sql("update casual_match set build_at = now() - interval '1 second' where outcome is null").update();
		return id;
	}

	private void runOutOfTime() {
		db.sql("update casual_match set ends_at = now() - interval '1 second' where outcome is null").update();
	}

	private JsonNode show(String id) throws Exception {
		return read(web.perform(get("/api/casual/" + id).cookie(player)));
	}

	private Level caseOf(String id) {
		return cases.find(Mode.CASUAL, db.sql("select case_id from casual_match where id = ?::uuid").param(id).query(String.class).single()).orElseThrow();
	}

	private String reference(String id) {
		return json.writeValueAsString(caseOf(id).referenceDesigns().getFirst().design());
	}

	/** Only the server knows it. */
	private long seed(String id) {
		return db.sql("select seed from casual_match where id = ?::uuid").param(id).query(Long.class).single();
	}

	private UUID guest() {
		return UUID.fromString(player.getValue());
	}

	/** Gives the opponent this result, and submits a reference design. Both numbers are compared with that design's own. */
	private JsonNode play(int gap, int extraCost) throws Exception {
		return submit(gap, extraCost, "SAVED").get("result");
	}

	private JsonNode submit(int gap, int extraCost, String kind) throws Exception {
		String id = startBuilding();
		Level level = caseOf(id);
		Result own = engine.run(level.referenceDesigns().getFirst().design(), level.complete(), seed(id));
		db.sql("update casual_match set opponent_score = ?, opponent_cost = ?, kind = ? where id = ?::uuid")
			.params(own.score().total() + gap, own.overall().cost() + extraCost, kind, id)
			.update();
		return read(send("/" + id + "/submit", reference(id), player));
	}

	private static void isDecided(JsonNode result, String outcome, String reason) {
		assertThat(result.get("outcome").asString()).isEqualTo(outcome);
		assertThat(result.get("reason").asString()).isEqualTo(reason);
	}

	/** Statuses of the same request sent many times at once. */
	private Map<Integer, Long> atOnce(String path, String body) throws Exception {
		List<Callable<Integer>> all = new ArrayList<>();
		for (int i = 0; i < 8; i++) {
			all.add(() -> send(path, body, player).andReturn().getResponse().getStatus());
		}
		try (ExecutorService threads = Executors.newFixedThreadPool(all.size())) {
			List<Integer> statuses = new ArrayList<>();
			for (Future<Integer> each : threads.invokeAll(all)) {
				statuses.add(each.get());
			}
			return statuses.stream().collect(Collectors.groupingBy(each -> each, Collectors.counting()));
		}
	}

	@Test
	void aGuestWhoNeverPlayedCanStart() throws Exception {
		web.perform(get("/api/casual")).andExpect(status().isOk()).andExpect(jsonPath("$.open").isEmpty());
		assertThat(db.sql("select count(*) from guest").query(Integer.class).single()).isZero();
		JsonNode match = show(start());
		assertThat(match.get("phase").asString()).isEqualTo("READ");
		assertThat(match.get("msLeft").asLong()).isBetween(25_000L, 30_000L);
		assertThat(match.get("testsLeft").asInt()).isEqualTo(2);
		assertThat(match.get("opponent").get("name").asString()).isIn(balance.casual().names());
		assertThat(match.get("opponent").get("status").asString()).isEqualTo("READING");
		assertThat(match.get("problem").get("title").asString()).isEqualTo(cases.of(Mode.CASUAL).getFirst().title());
	}

	@Test
	void nothingHiddenIsSentBeforeTheEnd() throws Exception {
		String id = startBuilding();
		String shown = show(id).toString();
		String tested = read(send("/" + id + "/test", reference(id), player)).toString();
		assertThat(show(id).get("result").isNull()).isTrue();
		assertThat(shown).doesNotContainIgnoringCase("hidden")
			.doesNotContain("failures", "referenceDesigns", "seed", "skill", "tries", "bot", "simplified", "lesson", "source");
		assertThat(shown + tested).doesNotContain("\"score\"", "opponent_", "opponentDesign");
		Level level = caseOf(id);
		int flows = show(id).get("problem").get("flows").size();
		assertThat(flows).isEqualTo(level.flows().size()).isLessThan(level.complete().flows().size());
	}

	@Test
	void practiceLeavesOutTheHiddenParts() throws Exception {
		String id = startBuilding();
		Level level = caseOf(id);
		JsonNode tested = read(send("/" + id + "/test", reference(id), player));
		Result known = engine.run(level.referenceDesigns().getFirst().design(), level.known(), seed(id));
		assertThat(tested).isEqualTo(json.valueToTree(new LevelController.TestResult(known.overall(), known.timeline())));
	}

	@Test
	void theCaseIsReadBeforeAnythingIsBuilt() throws Exception {
		String id = start();
		send("/" + id + "/test", reference(id), player).andExpect(status().isConflict()).andExpect(jsonPath("$.issues[0].code").value("reading"));
		send("/" + id + "/submit", reference(id), player).andExpect(status().isConflict());
		assertThat(show(id).get("testsLeft").asInt()).isEqualTo(2);
	}

	@Test
	void comingBackGoesOnWithTheSameMatch() throws Exception {
		String id = startBuilding();
		db.sql("update casual_match set ends_at = now() + interval '100 seconds'").update();
		read(send("/" + id + "/test", reference(id), player));
		assertThat(start()).isEqualTo(id);
		web.perform(get("/api/casual").cookie(player)).andExpect(jsonPath("$.open.match").value(id));
		JsonNode match = show(id);
		assertThat(match.get("phase").asString()).isEqualTo("BUILD");
		assertThat(match.get("msLeft").asLong()).isBetween(90_000L, 100_000L);
		assertThat(match.get("testsLeft").asInt()).isEqualTo(1);
	}

	@Test
	void manyStartsAtOnceMakeOneMatch() throws Exception {
		start();
		runOutOfTime();
		atOnce("", "{}");
		assertThat(db.sql("select count(*) from casual_match where outcome is null").query(Integer.class).single()).isEqualTo(1);
		assertThat(db.sql("select count(*) from casual_match").query(Integer.class).single()).isEqualTo(2);
	}

	@Test
	void aThirdTestIsRefusedAndABrokenBoardCostsNone() throws Exception {
		String id = startBuilding();
		send("/" + id + "/test", "{\"nodes\":[],\"links\":[]}", player).andExpect(status().isUnprocessableContent());
		assertThat(show(id).get("testsLeft").asInt()).isEqualTo(2);
		read(send("/" + id + "/test", reference(id), player));
		read(send("/" + id + "/test", reference(id), player));
		send("/" + id + "/test", reference(id), player).andExpect(status().isConflict())
			.andExpect(jsonPath("$.issues[0].code").value("no_tests"));
		read(send("/" + id + "/submit", reference(id), player));
	}

	@Test
	void eightTestsAtOnceAreStillTwo() throws Exception {
		String id = startBuilding();
		assertThat(atOnce("/" + id + "/test", reference(id))).isEqualTo(Map.of(200, 2L, 409, 6L));
	}

	@Test
	void eightSubmitsAtOnceEndTheMatchOnce() throws Exception {
		String id = startBuilding();
		db.sql("update casual_match set opponent_score = 0").update();
		assertThat(atOnce("/" + id + "/submit", reference(id))).isEqualTo(Map.of(200, 1L, 409, 7L));
		assertThat(matches.skill(guest())).isEqualTo(balance.casual().startSkill() + balance.casual().skillStep());
		assertThat(matches.casualWins(guest())).isEqualTo(1);
		send("/" + id + "/submit", reference(id), player).andExpect(status().isConflict()).andExpect(jsonPath("$.issues[0].code").value("over"));
		send("/" + id + "/test", reference(id), player).andExpect(status().isConflict());
		show(id);
		assertThat(matches.skill(guest())).isEqualTo(balance.casual().startSkill() + balance.casual().skillStep());
	}

	@Test
	void nobodyElseCanSeeOrPlayTheMatch() throws Exception {
		String id = startBuilding();
		Cookie owner = player;
		player = null;
		start();
		for (Cookie other : new Cookie[] { player, null }) {
			var look = get("/api/casual/" + id);
			web.perform(other == null ? look : look.cookie(other)).andExpect(status().isNotFound());
			send("/" + id + "/test", reference(id), other).andExpect(status().isNotFound());
			send("/" + id + "/submit", reference(id), other).andExpect(status().isNotFound());
		}
		player = owner;
		JsonNode untouched = show(id);
		assertThat(untouched.get("phase").asString()).isEqualTo("BUILD");
		assertThat(untouched.get("testsLeft").asInt()).isEqualTo(2);
	}

	@Test
	void runningOutOfTimeIsALossThatCountsOnce() throws Exception {
		String id = startBuilding();
		runOutOfTime();
		send("/" + id + "/submit", reference(id), player).andExpect(status().isConflict()).andExpect(jsonPath("$.issues[0].code").value("over"));
		for (int i = 0; i < 3; i++) {
			JsonNode match = show(id);
			assertThat(match.get("phase").asString()).isEqualTo("OVER");
			isDecided(match.get("result"), "LOSS", "TIME");
			assertThat(match.get("result").get("you").isNull()).isTrue();
			assertThat(match.get("result").get("opponent").get("design").get("nodes").size()).isPositive();
		}
		assertThat(matches.skill(guest())).isEqualTo(balance.casual().startSkill() - balance.casual().skillStep());
		web.perform(get("/api/casual").cookie(player)).andExpect(jsonPath("$.open").isEmpty());
		assertThat(start()).isNotEqualTo(id);
	}

	@Test
	void aLossWhileAwayIsShownUntilTheNextMatch() throws Exception {
		String id = startBuilding();
		assertThat(lobby().get("missed").isNull()).isTrue();
		runOutOfTime();
		for (int visit = 0; visit < 2; visit++) {
			JsonNode lobby = lobby();
			assertThat(lobby.get("open").isNull()).isTrue();
			assertThat(lobby.get("missed").get("id").asString()).isEqualTo(id);
		}
		assertThat(matches.skill(guest())).isEqualTo(balance.casual().startSkill() - balance.casual().skillStep());
		startBuilding();
		assertThat(lobby().get("missed").isNull()).isTrue();
	}

	@Test
	void aLossAfterSubmittingIsNotShownAsMissed() throws Exception {
		play(50, 0);
		assertThat(lobby().get("missed").isNull()).isTrue();
	}

	private JsonNode lobby() throws Exception {
		return read(web.perform(get("/api/casual").cookie(player)));
	}

	@Test
	void winLossAndDraw() throws Exception {
		isDecided(play(-3, -100), "WIN", "SCORE");
		db.sql("truncate casual_match cascade").update();
		isDecided(play(3, 100), "LOSS", "SCORE");
		db.sql("truncate casual_match cascade").update();
		isDecided(play(2, 10), "WIN", "COST");
		db.sql("truncate casual_match cascade").update();
		isDecided(play(-2, -10), "LOSS", "COST");
		db.sql("truncate casual_match cascade").update();
		isDecided(play(2, 0), "DRAW", "EVEN");
		assertThat(matches.skill(guest())).isEqualTo(balance.casual().startSkill());
	}

	@Test
	void aBotWithinTwoPointsPlaysQuickFire() throws Exception {
		assertThat(submit(3, 0, "BOT").get("phase").asString()).isEqualTo("OVER");
		db.sql("truncate casual_match cascade").update();
		JsonNode match = submit(-2, 50, "BOT");
		String id = match.get("id").asString();
		assertThat(match.get("phase").asString()).isEqualTo("QUICK");
		assertThat(match.get("result").isNull()).isTrue();
		assertThat(match.at("/quick/asked").size()).isZero();
		assertThat(match.at("/opponent/status").asString()).isEqualTo("ANSWERING");
		send("/" + id + "/submit", reference(id), player).andExpect(status().isConflict()).andExpect(jsonPath("$.issues[0].code").value("submitted"));
		assertThat(start()).isEqualTo(id);

		// Knowing every answer at once is faster than any bot.
		for (int question = 0; question < balance.quick().questions(); question++) {
			db.sql("update casual_match set quick_at = now() - make_interval(secs => ?)").param(quickFire.opensAfterSeconds(question) + 1).update();
			JsonNode open = show(id);
			assertThat(open.at("/quick/asked").size()).isEqualTo(question + 1);
			assertThat(open.toString()).doesNotContain("BOT", "fastest", "opponentAnswers", "answers\"");
			assertThat(open.at("/quick/asked/" + question + "/right").isNull()).isTrue();
			assertThat(read(send("/" + id + "/answer", "{\"question\":" + question + ",\"choice\":" + right(id, question) + "}", player))
				.at("/quick/asked/" + question + "/yours").asInt()).isEqualTo(right(id, question));
		}
		db.sql("update casual_match set quick_at = now() - interval '1 hour'").update();
		JsonNode over = show(id);
		isDecided(over.get("result"), "WIN", "QUICK");
		assertThat(over.at("/quick/asked").valueStream().map(asked -> asked.get("point").asString())).containsOnly("YOU");
		assertThat(over.at("/quick/asked").valueStream().map(asked -> asked.get("theirMs").asInt()))
			.allMatch(ms -> ms >= 5000 && ms < balance.quick().answerSeconds() * 1000);
		assertThat(matches.skill(guest())).isEqualTo(balance.casual().startSkill() + balance.casual().skillStep());
	}

	private int right(String id, int question) {
		String asked = db.sql("select questions ->> ? from casual_match where id = ?::uuid").params(question, id).query(String.class).single();
		return quickFire.ask(asked, seed(id)).right();
	}

	@Test
	void bothDesignsFaceTheSameFinalTest() throws Exception {
		String id = startBuilding();
		Level level = caseOf(id);
		web.perform(get("/api/casual/" + id + "/review").cookie(player)).andExpect(status().isConflict()).andExpect(jsonPath("$.issues[0].code").value("no_review"));
		JsonNode result = read(send("/" + id + "/submit", reference(id), player)).get("result");
		for (String side : List.of("you", "opponent")) {
			Design design = json.treeToValue(result.get(side).get("design"), Design.class);
			Result again = engine.run(design, level.complete(), seed(id));
			assertThat(result.get(side)).isEqualTo(json.valueToTree(new MatchController.Side(design, again.score().total(), again.score(), again.overall(), again.timeline(), null)));
		}
		assertThat(result.get("opponent").get("score").get("total").asInt())
			.isEqualTo(db.sql("select opponent_score from casual_match").query(Integer.class).single());
		assertThat(read(web.perform(get("/api/casual/" + id + "/review").cookie(player))).get("marks").size())
			.isEqualTo(result.get("you").get("design").get("nodes").size());
		assertThat(show(id).get("result")).isEqualTo(result);
	}

	@Test
	void winningLeadsToStrongerOpponents() throws Exception {
		for (int i = 0; i < 4; i++) {
			play(-50, 0);
		}
		for (int i = 0; i < 6; i++) {
			start();
			runOutOfTime();
		}
		List<Integer> ideas = db.sql("select bot_tries from casual_match order by build_at").query(Integer.class).list();
		assertThat(ideas).containsExactly(21, 21, 33, 33, 33, 33, 33, 21, 21, 21);
		assertThat(db.sql("select count(bot_tries)::float / count(*) from casual_match").query(Double.class).single()).isEqualTo(1);
	}

	@Test
	void theTwoCasesTakeTurns() throws Exception {
		List<String> titles = new ArrayList<>();
		for (int i = 0; i < 3; i++) {
			titles.add(show(start()).get("problem").get("title").asString());
			runOutOfTime();
		}
		assertThat(titles).containsExactly(cases.of(Mode.CASUAL).get(0).title(), cases.of(Mode.CASUAL).get(1).title(), cases.of(Mode.CASUAL).get(0).title());
	}

	@Test
	void theFirstWinEarnsABadgeOnceAndNoXp() throws Exception {
		assertThat(play(50, 0).get("badge").isNull()).isTrue();
		assertThat(play(-50, 0).get("badge").asString()).isEqualTo("first-casual-win");
		assertThat(play(-50, 0).get("badge").isNull()).isTrue();
		db.sql("insert into account (guest_id, name, password) values (?, 'tester', 'unused')").param(guest()).update();
		web.perform(get("/api/profile").with(SignedIn.as(guest())))
			.andExpect(jsonPath("$.progress.xp").value(0))
			.andExpect(jsonPath("$.progress.badges[?(@.earned == true)].id").value("first-casual-win"));
	}

	@Test
	void aCaseCannotBeTriedAsASoloLevel() throws Exception {
		web.perform(get("/api/levels/casual-1")).andExpect(status().isNotFound());
		web.perform(post("/api/levels/casual-1/submit").contentType(MediaType.APPLICATION_JSON)
			.content(json.writeValueAsString(cases.of(Mode.CASUAL).getFirst().startingDesign()))).andExpect(status().isNotFound());
	}
}
