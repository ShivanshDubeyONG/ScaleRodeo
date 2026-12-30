package game.play;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;

import java.util.List;
import java.util.Map;
import java.util.UUID;

import javax.sql.DataSource;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.core.io.ClassPathResource;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.jdbc.datasource.init.ResourceDatabasePopulator;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.test.web.servlet.MockMvc;

import game.engine.Design;
import game.engine.Engine;
import game.problem.Cases;
import game.problem.Level;
import game.problem.Mode;
import game.search.Review;
import game.search.Reviewer;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/** What keeps going wrong in a player's matches: what is saved, what is counted, and who gets to see it. Against real PostgreSQL. */
@SpringBootTest
@AutoConfigureMockMvc
class MistakesApiTest {

	@Autowired
	private MockMvc web;

	@Autowired
	private JdbcClient db;

	@Autowired
	private DataSource source;

	@Autowired
	private JsonMapper json;

	@Autowired
	private Cases cases;

	@Autowired
	private Engine engine;

	@Autowired
	private Reviewer reviewer;

	@Autowired
	private Attempts attempts;

	@Autowired
	private Matches matches;

	private UUID asha;

	private UUID ben;

	/** So that every match ends later than the one before. */
	private int ended;

	@BeforeEach
	void clean() {
		db.sql("truncate guest cascade").update();
		asha = account("asha");
		ben = account("ben");
		ended = 0;
	}

	private UUID account(String name) {
		UUID guest = attempts.newGuest();
		db.sql("insert into account (guest_id, name, password) values (?, ?, 'unused')").params(guest, name).update();
		return guest;
	}

	private MockHttpServletResponse look(String path, UUID as) throws Exception {
		return web.perform(get("/api" + path).with(SignedIn.as(as))).andReturn().getResponse();
	}

	private MockHttpServletResponse send(String path, Object body, UUID as) throws Exception {
		return web.perform(post("/api" + path).with(SignedIn.as(as)).contentType(MediaType.APPLICATION_JSON).content(json.writeValueAsString(body)))
			.andReturn()
			.getResponse();
	}

	private JsonNode ok(MockHttpServletResponse response) throws Exception {
		assertThat(response.getStatus()).as(response.getContentAsString()).isEqualTo(200);
		return json.readTree(response.getContentAsString());
	}

	/** "OVERLOADED database, 3 of 5" from the player's own profile, or "nothing in 5". */
	private String pattern() throws Exception {
		JsonNode mistakes = ok(look("/profile", asha)).get("mistakes");
		JsonNode most = mistakes.get("most");
		String matches = mistakes.get("matches").asString();
		return most.isNull() ? "nothing in " + matches
				: most.get("reason").asString() + (most.get("type").isNull() ? "" : " " + most.get("type").asString()) + ", " + most.get("times").asInt() + " of " + matches;
	}

	/** A finished match with a design, as a submission saves it. */
	private void ended(String kind, String mode, String reason, String bottleneck, String type) {
		db.sql("""
				insert into casual_match (id, guest_id, case_id, seed, build_at, ends_at, tests_left, opponent, opponent_design, opponent_score, opponent_cost,
				    design, score, cost, kind, mode, outcome, reason, bottleneck, bottleneck_type, rating, opponent_rating, arena, finished_at)
				values (?, ?, 'case-1', 1, now(), now(), 0, 'Mira', '{"nodes":[],"links":[]}', 40, 0, '{"nodes":[],"links":[]}', 90, 1, ?, ?, 'WIN', ?, ?, ?,
				    800, 800, 1, now() - interval '1 day' + ? * interval '1 minute')""")
			.params(UUID.randomUUID(), asha, kind, mode, reason, bottleneck, type, ended++)
			.update();
	}

	private void ended(String bottleneck, String type) {
		ended("BOT", "CASUAL", "SCORE", bottleneck, type);
	}

	/** Starts a Casual match that can be built in right away. */
	private String startBuilding() throws Exception {
		String id = ok(send("/casual", Map.of(), asha)).get("match").asString();
		// So far behind that the scores are never close, which would lead to quick-fire.
		db.sql("update casual_match set build_at = now() - interval '1 second', opponent_score = -50 where outcome is null").update();
		return id;
	}

	private Level caseOf(String id) {
		return cases.find(Mode.CASUAL, db.sql("select case_id from casual_match where id = ?::uuid").param(id).query(String.class).single()).orElseThrow();
	}

	private Map<String, Object> saved(String id) {
		return db.sql("select bottleneck, bottleneck_type, score, design::text from casual_match where id = ?::uuid").param(id).query().singleRow();
	}

	@Test
	void aSubmissionSavesWhatItsFinalTestShowedOnce() throws Exception {
		String id = startBuilding();
		assertThat(saved(id).get("bottleneck")).as("nothing before the final test").isNull();
		Level level = caseOf(id);
		// A good design without one of its components, so that something goes wrong.
		Design weak = level.referenceDesigns().getFirst().design();
		for (var node : weak.nodes()) {
			Design less = new Design(weak.nodes().stream().filter(each -> !each.equals(node)).toList(),
					weak.links().stream().filter(link -> !link.from().equals(node.id()) && !link.to().equals(node.id())).toList());
			if (send("/casual/" + id + "/test", less, asha).getStatus() == 200) {
				weak = less;
				break;
			}
		}
		long seed = db.sql("select seed from casual_match where id = ?::uuid").param(id).query(Long.class).single();
		Review.Bottleneck expected = reviewer.bottleneck(engine.run(weak, level.complete(), seed), level.complete());
		assertThat(expected).isNotNull();

		ok(send("/casual/" + id + "/submit", weak, asha));
		Map<String, Object> first = saved(id);
		assertThat(first.get("bottleneck")).isEqualTo(expected.reason().name());
		if (!expected.components().isEmpty()) {
			String type = weak.nodes().stream().filter(node -> node.id().equals(expected.components().getFirst())).findFirst().orElseThrow().type();
			assertThat(first.get("bottleneck_type")).isEqualTo(type);
		}
		JsonNode review = ok(look("/casual/" + id + "/review", asha)).get("bottleneck");
		assertThat(review).as("the same as in the full review").isEqualTo(json.valueToTree(expected));

		assertThat(send("/casual/" + id + "/submit", level.referenceDesigns().getLast().design(), asha).getStatus()).isEqualTo(409);
		assertThat(saved(id)).as("a second try changes nothing").isEqualTo(first);
		for (int reload = 0; reload < 3; reload++) {
			assertThat(pattern()).isEqualTo("nothing in 1");
		}
	}

	@Test
	void aMatchThatIsNotOverIsNotCounted() throws Exception {
		ended("OVERLOADED", "database");
		ended("OVERLOADED", "database");
		String id = startBuilding();
		db.sql("update casual_match set design = '{\"nodes\":[],\"links\":[]}', bottleneck = 'OVERLOADED', bottleneck_type = 'database', kind = 'LIVE', score = 1, cost = 1 where id = ?::uuid")
			.param(id)
			.update();
		assertThat(matches.mistakes(asha)).as("the opponent is still building").hasSize(2);
		db.sql("update casual_match set outcome = 'WIN', reason = 'SCORE', finished_at = now() where id = ?::uuid").param(id).update();
		assertThat(matches.mistakes(asha)).hasSize(3);
	}

	@Test
	void aPatternNeedsThreeMatchesAndARepeat() throws Exception {
		assertThat(pattern()).isEqualTo("nothing in 0");
		ended("OVERLOADED", "database");
		ended("OVERLOADED", "database");
		assertThat(pattern()).as("two are too few").isEqualTo("nothing in 2");
		ended("NONE", null);
		assertThat(pattern()).as("a match without a bottleneck counts too").isEqualTo("OVERLOADED database, 2 of 3");
		assertThat(pattern()).as("after a reload").isEqualTo("OVERLOADED database, 2 of 3");
		ended("OVERLOADED", "app-server");
		ended("DOWN", "database");
		assertThat(pattern()).as("the cause and the component both have to be the same").isEqualTo("OVERLOADED database, 2 of 5");
		ended("OVERLOADED", "app-server");
		assertThat(pattern()).as("of two equal ones, the latest").isEqualTo("OVERLOADED app-server, 2 of 6");
		ended("OVERLOADED", "database");
		assertThat(pattern()).isEqualTo("OVERLOADED database, 3 of 7");
	}

	@Test
	void withoutARepeatThereIsNoPattern() throws Exception {
		ended("OVERLOADED", "database");
		ended("SLOW", "database");
		ended("NONE", null);
		ended("NONE", null);
		ended("NONE", null);
		assertThat(pattern()).as("doing well is no mistake").isEqualTo("nothing in 5");
		ended("FAR", null);
		ended("FAR", null);
		assertThat(pattern()).as("no component is to blame").isEqualTo("FAR, 2 of 7");
	}

	@Test
	void onlyTheLatestTenMatchesCount() throws Exception {
		for (int i = 0; i < 5; i++) {
			ended("OVERLOADED", "database");
		}
		for (int i = 0; i < 6; i++) {
			ended("NONE", null);
		}
		assertThat(pattern()).isEqualTo("OVERLOADED database, 4 of 10");
		ended("NONE", null);
		ended("NONE", null);
		ended("NONE", null);
		assertThat(pattern()).as("the old ones are out of sight").isEqualTo("nothing in 10");
	}

	@Test
	void liveSavedAndBotMatchesCountAndTheRestDoesNot() throws Exception {
		ended("LIVE", "CASUAL", "SCORE", "OVERLOADED", "database");
		ended("SAVED", "RANKED", "COST", "OVERLOADED", "database");
		ended("BOT", "RANKED", "QUICK", "OVERLOADED", "database");
		ended("LIVE", "RANKED", "QUICK_EVEN", "OVERLOADED", "database");
		ended("BOT", "CASUAL", "EVEN", "OVERLOADED", "database");
		assertThat(pattern()).isEqualTo("OVERLOADED database, 5 of 5");
		ended("CHALLENGE", "CASUAL", "SCORE", "OVERLOADED", "database");
		for (String reason : List.of("TIME", "THEIR_TIME", "BOTH_TIME", "LEFT", "THEY_LEFT", "BOTH_LEFT")) {
			ended("LIVE", "CASUAL", reason, "OVERLOADED", "database");
		}
		assertThat(pattern()).as("no challenges and no forfeits").isEqualTo("OVERLOADED database, 5 of 5");
		ended("BOT", "CASUAL", "SCORE", null, null);
		ended("BOT", "CASUAL", null, null, null);
		assertThat(pattern()).as("matches from before").isEqualTo("OVERLOADED database, 5 of 5");
	}

	@Test
	void nobodyElseSeesThem() throws Exception {
		for (int i = 0; i < 3; i++) {
			ended("OVERLOADED", "geo-index");
		}
		assertThat(pattern()).isEqualTo("OVERLOADED geo-index, 3 of 3");
		String shown = look("/players/asha", ben).getContentAsString();
		assertThat(json.readTree(shown).get("recent").size()).as("a public profile").isEqualTo(3);
		assertThat(json.readTree(shown).get("mistakes").isNull()).isTrue();
		assertThat(shown).doesNotContain("OVERLOADED", "geo-index", "bottleneck");

		db.sql("insert into friend (from_id, to_id, accepted) values (?, ?, true)").params(asha, ben).update();
		String toFriend = look("/players/asha", ben).getContentAsString();
		assertThat(json.readTree(toFriend).get("relation").asString()).isEqualTo("FRIENDS");
		assertThat(toFriend).as("not even friends").doesNotContain("OVERLOADED", "geo-index");

		ok(send("/profile", Map.of("hidden", true), asha));
		assertThat(pattern()).as("a private profile shows its owner everything").isEqualTo("OVERLOADED geo-index, 3 of 3");
		assertThat(look("/players/asha", ben).getContentAsString()).doesNotContain("OVERLOADED", "geo-index");
		db.sql("delete from friend").update();
		assertThat(look("/players/asha", ben).getContentAsString()).doesNotContain("OVERLOADED", "geo-index");
		assertThat(ok(look("/profile", ben)).at("/mistakes/matches").asInt()).as("each player has their own").isZero();
	}

	/** The new columns on a database that has matches already, twice, as on two starts. */
	@Test
	void aDatabaseFromBeforeKeepsItsMatches() throws Exception {
		ended("OVERLOADED", "database");
		ended("NONE", null);
		db.sql("alter table casual_match drop column bottleneck, drop column bottleneck_type").update();
		String everything = "select * from casual_match order by finished_at";
		List<Map<String, Object>> before = db.sql(everything).query().listOfRows();
		for (int start = 0; start < 2; start++) {
			new ResourceDatabasePopulator(new ClassPathResource("schema.sql")).execute(source);
		}
		List<Map<String, Object>> after = db.sql(everything).query().listOfRows();
		assertThat(after).hasSize(2).allSatisfy(match -> assertThat(match).containsEntry("bottleneck", null).containsEntry("bottleneck_type", null));
		after.forEach(match -> match.keySet().removeAll(List.of("bottleneck", "bottleneck_type")));
		assertThat(after.toString()).isEqualTo(before.toString());

		JsonNode profile = ok(look("/profile", asha));
		assertThat(profile.get("recent").size()).isEqualTo(2);
		assertThat(profile.at("/recent/0/score").asInt()).isEqualTo(90);
		assertThat(pattern()).isEqualTo("nothing in 0");
	}
}
