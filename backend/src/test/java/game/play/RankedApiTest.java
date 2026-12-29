package game.play;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.test.web.servlet.MockMvc;

import game.engine.Balance;
import game.engine.Design;
import game.engine.Engine;
import game.engine.Result;
import game.engine.Result.Score;
import game.problem.Cases;
import game.problem.Level;
import game.problem.Mode;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/** Whole Ranked matches with an account, with real requests against real PostgreSQL. */
@SpringBootTest
@AutoConfigureMockMvc
class RankedApiTest {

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
	private Attempts attempts;

	private UUID player;

	@BeforeEach
	void clean() {
		db.sql("truncate daily_answer, casual_match, attempt, account, guest cascade").update();
		player = account("first", true);
	}

	private UUID account(String name, boolean clearedLevelFive) {
		UUID guest = attempts.newGuest();
		db.sql("insert into account (guest_id, name, password) values (?, ?, 'unused')").params(guest, name).update();
		if (clearedLevelFive) {
			attempts.save(guest, "solo-5", level().startingDesign(), new Score(50, 1, 0, 0, 0));
		}
		return guest;
	}

	/** The case a new player gets first. */
	private Level level() {
		return cases.of(Mode.RANKED).getFirst();
	}

	private Level levelOf(String match) {
		return cases.find(Mode.RANKED, db.sql("select case_id from casual_match where id = ?::uuid").param(match).query(String.class).single())
			.orElseThrow();
	}

	private static Design best(Level level) {
		return level.referenceDesigns().getFirst().design();
	}

	private String reference() {
		return json.writeValueAsString(best(level()));
	}

	private MockHttpServletResponse send(String path, String body, UUID as) throws Exception {
		var request = post("/api" + path).contentType(MediaType.APPLICATION_JSON).content(body);
		MockHttpServletResponse response = web.perform(as == null ? request : request.with(SignedIn.as(as))).andReturn().getResponse();
		if (!response.getContentAsString().contains("\"phase\":\"QUICK\"")) {
			return response;
		}
		// A bot was close enough for quick-fire. Its time runs out here, because these tests are about the match before it.
		db.sql("update casual_match set quick_at = now() - interval '1 hour' where outcome is null").update();
		return look(path.substring(0, path.lastIndexOf('/')), as);
	}

	private MockHttpServletResponse look(String path, UUID as) throws Exception {
		return web.perform(as == null ? get("/api" + path) : get("/api" + path).with(SignedIn.as(as))).andReturn().getResponse();
	}

	private JsonNode ok(MockHttpServletResponse response) throws Exception {
		assertThat(response.getStatus()).as(response.getContentAsString()).isEqualTo(200);
		return json.readTree(response.getContentAsString());
	}

	private void refused(MockHttpServletResponse response, int status, String code) throws Exception {
		assertThat(response.getStatus()).as(response.getContentAsString()).isEqualTo(status);
		assertThat(json.readTree(response.getContentAsString()).at("/issues/0/code").asString()).isEqualTo(code);
	}

	private String startBuilding(UUID as) throws Exception {
		String id = ok(send("/ranked", "{}", as)).get("match").asString();
		db.sql("update casual_match set build_at = now() - interval '1 second' where id = ?::uuid").param(id).update();
		return id;
	}

	private void runOutOfTime() {
		db.sql("update casual_match set ends_at = now() - interval '1 second' where outcome is null").update();
	}

	/** Gives the opponent the player's rating and this result, compared with the reference design the player submits. */
	private String readyFor(int gap) throws Exception {
		String id = startBuilding(player);
		long seed = db.sql("select seed from casual_match where id = ?::uuid").param(id).query(Long.class).single();
		Result own = engine.run(best(levelOf(id)), levelOf(id).complete(), seed);
		db.sql("update casual_match set kind = 'SAVED', opponent_rating = rating, opponent_score = ?, opponent_cost = ? where id = ?::uuid")
			.params(own.score().total() + gap, own.overall().cost(), id)
			.update();
		return id;
	}

	private JsonNode play(int gap) throws Exception {
		String id = readyFor(gap);
		return ok(send("/ranked/" + id + "/submit", json.writeValueAsString(best(levelOf(id))), player)).get("result");
	}

	private static void moved(JsonNode result, String outcome, int before, int after) {
		assertThat(result.get("outcome").asString()).isEqualTo(outcome);
		assertThat(result.at("/rating/before").asInt()).isEqualTo(before);
		assertThat(result.at("/rating/after").asInt()).isEqualTo(after);
	}

	@Test
	void itNeedsAnAccountAndAStarAtLevelFive() throws Exception {
		refused(look("/ranked", null), 401, "sign_in");
		refused(send("/ranked", "{}", null), 401, "sign_in");
		UUID beginner = account("beginner", false);
		assertThat(ok(look("/ranked", beginner)).at("/standing/clearFirst/id").asString()).isEqualTo("solo-5");
		refused(send("/ranked", "{}", beginner), 409, "not_open");
		attempts.save(beginner, "solo-5", level().startingDesign(), new Score(10, 0, 0, 0, 0));
		refused(send("/ranked", "{}", beginner), 409, "not_open");
		attempts.save(beginner, "solo-5", level().startingDesign(), new Score(50, 1, 0, 0, 0));
		assertThat(ok(look("/ranked", beginner)).at("/standing/clearFirst").isNull()).isTrue();
		ok(send("/ranked", "{}", beginner));
	}

	@Test
	void everyoneStartsAt800InArenaOneWithThreeMinutes() throws Exception {
		JsonNode lobby = ok(look("/ranked", player));
		assertThat(lobby.at("/standing/rating").asInt()).isEqualTo(800);
		assertThat(lobby.at("/standing/arena").asInt()).isEqualTo(1);
		assertThat(lobby.get("buildSeconds").asInt()).isEqualTo(180);
		assertThat(ok(look("/casual", player)).get("standing").isNull()).isTrue();
		JsonNode match = ok(look("/ranked/" + startBuilding(player), player));
		assertThat(match.get("phase").asString()).isEqualTo("BUILD");
		assertThat(match.get("msLeft").asLong()).isBetween(190_000L, 210_000L); // the reading time was skipped, not the building time
		assertThat(match.at("/problem/title").asString()).isEqualTo(level().title());
		assertThat(match.get("rating").asInt()).isEqualTo(800);
	}

	@Test
	void withoutASavedOpponentItIsABotOfTheSameLevel() throws Exception {
		String id = startBuilding(player);
		JsonNode opponent = ok(look("/ranked/" + id, player)).get("opponent");
		assertThat(opponent.get("name").asString()).isIn(balance.casual().names());
		assertThat(opponent.get("rating").asInt()).isBetween(775, 825);
		assertThat(db.sql("select bot_tries from casual_match").query(Integer.class).single())
			.isEqualTo(balance.ranked().arena(1).botFor(balance.ranked().startRating()).most());
		assertThat(db.sql("select count(*) from casual_match where saved_from is null").query(Integer.class).single()).isEqualTo(1);
	}

	@Test
	void nothingHiddenIsSentBeforeTheEnd() throws Exception {
		for (Level level : cases.of(Mode.RANKED).stream().filter(each -> each.chapter() == 1).toList()) {
			String id = startBuilding(player);
			String shown = look("/ranked/" + id, player).getContentAsString();
			String design = json.writeValueAsString(best(level));
			String tested = send("/ranked/" + id + "/test", design, player).getContentAsString();
			assertThat(json.readTree(shown).at("/problem/title").asString()).isEqualTo(level.title());
			assertThat(shown + tested).doesNotContainIgnoringCase("hidden")
				.doesNotContain("failures", "referenceDesigns", "seed", "\"tries\"", "botTries", "bot\"", "savedFrom", "simplified", "lesson", "source",
						"\"score\"", "opponentDesign", level.source().url());
			// The test run is the traffic the player was told about, second by second, and nobody is down.
			long seed = db.sql("select seed from casual_match where id = ?::uuid").param(id).query(Long.class).single();
			assertThat(json.readTree(tested).get("timeline")).isEqualTo(json.valueToTree(engine.run(best(level), level.known(), seed).timeline()));
			assertThat(tested).doesNotContain("\"DOWN\"");
			assertThat(ok(send("/ranked/" + id + "/submit", design, player)).at("/result/source/url").asString()).isEqualTo(level.source().url());
		}
	}

	/** Starts a match, lets its time run out and says which case it was. */
	private String nextCase(UUID as) throws Exception {
		String id = startBuilding(as);
		runOutOfTime();
		assertThat(ok(look("/ranked", as)).get("open").isNull()).isTrue();
		return levelOf(id).id();
	}

	@Test
	void theThreeCasesOfArenaOneTakeTurns() throws Exception {
		List<String> had = new ArrayList<>();
		for (int i = 0; i < 7; i++) {
			had.add(nextCase(player));
		}
		assertThat(had).containsExactly("ranked-1", "ranked-2", "ranked-3", "ranked-1", "ranked-2", "ranked-3", "ranked-1");
	}

	@Test
	void whoeverPlayedWhenThereWasOneCaseGetsANewOne() throws Exception {
		for (int i = 0; i < 3; i++) {
			nextCase(player);
		}
		db.sql("update casual_match set case_id = 'ranked-1'").update();
		assertThat(List.of(nextCase(player), nextCase(player), nextCase(player), nextCase(player))).containsExactly("ranked-2", "ranked-3", "ranked-1", "ranked-2");
	}

	@Test
	void comingBackKeepsTheCase() throws Exception {
		nextCase(player);
		String id = startBuilding(player);
		for (int i = 0; i < 3; i++) {
			assertThat(ok(send("/ranked", "{}", player)).get("match").asString()).isEqualTo(id);
			assertThat(ok(look("/ranked", player)).at("/open/match").asString()).isEqualTo(id);
			assertThat(ok(look("/ranked/" + id, player)).at("/problem/title").asString()).isEqualTo(cases.of(Mode.RANKED).get(1).title());
		}
	}

	@Test
	void aSavedDesignIsFromTheSameCase() throws Exception {
		UUID other = account("other", true);
		ok(send("/ranked/" + startBuilding(other) + "/submit", reference(), other));
		nextCase(player);
		String second = startBuilding(player);
		assertThat(db.sql("select bot_tries from casual_match where id = ?::uuid").param(second).query(Integer.class).optional())
			.as("nobody has played the second case, so it is a bot").isPresent();
		runOutOfTime();

		String theirs = startBuilding(other);
		String design = json.writeValueAsString(best(cases.of(Mode.RANKED).get(1)));
		ok(send("/ranked/" + theirs + "/submit", design, other));
		UUID third = account("third", true);
		assertThat(nextCase(third)).isEqualTo("ranked-1");
		String met = startBuilding(third);
		assertThat(levelOf(met).id()).isEqualTo("ranked-2");
		assertThat(db.sql("select saved_from::text from casual_match where id = ?::uuid").param(met).query(String.class).single()).isEqualTo(theirs);
	}

	@Test
	void aWinALossAndADrawMoveTheRating() throws Exception {
		moved(play(-10), "WIN", 800, 832);
		moved(play(10), "LOSS", 832, 808);
		moved(play(0), "DRAW", 808, 808);
		assertThat(matches.rating(player)).isEqualTo(808);
		assertThat(ok(look("/ranked", player)).at("/standing/rating").asInt()).isEqualTo(808);
	}

	@Test
	void afterFiveMatchesItMovesLess() throws Exception {
		for (int i = 0; i < 5; i++) {
			play(0);
		}
		moved(play(-10), "WIN", 800, 816);
	}

	@Test
	void sendingTheDesignAgainChangesNothing() throws Exception {
		String id = readyFor(-10);
		JsonNode result = ok(send("/ranked/" + id + "/submit", reference(), player)).get("result");
		moved(result, "WIN", 800, 832);
		for (int i = 0; i < 3; i++) {
			refused(send("/ranked/" + id + "/submit", reference(), player), 409, "over");
			assertThat(ok(look("/ranked/" + id, player)).get("result")).isEqualTo(result);
		}
		assertThat(matches.rating(player)).isEqualTo(832);
	}

	@Test
	void eightSubmitsAtOnceMoveTheRatingOnce() throws Exception {
		String id = readyFor(-10);
		List<Callable<Integer>> all = new ArrayList<>();
		for (int i = 0; i < 8; i++) {
			all.add(() -> send("/ranked/" + id + "/submit", reference(), player).getStatus());
		}
		List<Integer> statuses = new ArrayList<>();
		try (ExecutorService threads = Executors.newFixedThreadPool(8)) {
			for (Future<Integer> each : threads.invokeAll(all)) {
				statuses.add(each.get());
			}
		}
		assertThat(statuses).containsOnly(200, 409).filteredOn(status -> status == 200).hasSize(1);
		assertThat(matches.rating(player)).isEqualTo(832);
	}

	@Test
	void runningOutOfTimeIsALossThatCountsOnce() throws Exception {
		String id = readyFor(0);
		runOutOfTime();
		refused(send("/ranked/" + id + "/submit", reference(), player), 409, "over");
		for (int i = 0; i < 3; i++) {
			moved(ok(look("/ranked/" + id, player)).get("result"), "LOSS", 800, 776);
			JsonNode lobby = ok(look("/ranked", player));
			assertThat(lobby.at("/standing/rating").asInt()).isEqualTo(776);
			assertThat(lobby.at("/missed/id").asString()).isEqualTo(id);
		}
		assertThat(ok(look("/casual", player)).get("missed").isNull()).isTrue();
	}

	@Test
	void aSavedDesignComesBeforeABotAndOnlyOnce() throws Exception {
		UUID other = account("other", true);
		String theirs = startBuilding(other);
		ok(send("/ranked/" + theirs + "/submit", reference(), other));
		int theirRating = matches.rating(other);

		String id = startBuilding(player);
		JsonNode opponent = ok(look("/ranked/" + id, player)).get("opponent");
		assertThat(opponent.get("name").asString()).isEqualTo("other");
		assertThat(opponent.get("rating").asInt()).as("from when they played it").isEqualTo(800);
		assertThat(db.sql("select count(bot_tries) from casual_match where id = ?::uuid").param(id).query(Integer.class).single()).isZero();
		JsonNode result = ok(send("/ranked/" + id + "/submit", json.writeValueAsString(level().startingDesign()), player)).get("result");
		assertThat(result.at("/opponent/design")).isEqualTo(json.readTree(reference()));
		assertThat(result.get("outcome").asString()).isEqualTo("LOSS");
		assertThat(matches.rating(other)).as("only the active player's rating changes").isEqualTo(theirRating);

		nextCase(player);
		nextCase(player);
		String again = startBuilding(player);
		assertThat(levelOf(again)).isEqualTo(level());
		assertThat(ok(look("/ranked/" + again, player)).at("/opponent/name").asString()).as("not the same one again").isNotEqualTo("other");
	}

	@Test
	void aSavedDesignFromFarAwayIsNotUsed() throws Exception {
		UUID other = account("other", true);
		ok(send("/ranked/" + startBuilding(other) + "/submit", reference(), other));
		db.sql("update casual_match set rating = 901").update();
		assertThat(ok(look("/ranked/" + startBuilding(player), player)).at("/opponent/name").asString()).isNotEqualTo("other");
	}

	@Test
	void thereIsOneMatchAtATimeOverBothModes() throws Exception {
		JsonNode ranked = ok(send("/ranked", "{}", player));
		assertThat(ranked.get("mode").asString()).isEqualTo("RANKED");
		assertThat(ok(send("/casual", "{}", player))).isEqualTo(ranked);
		assertThat(ok(look("/casual", player)).get("open")).isEqualTo(ranked);
		refused(look("/casual/" + ranked.get("match").asString(), player), 404, "no_match");
	}

	@Test
	void casualAndRankedDoNotCountForEachOther() throws Exception {
		play(-10);
		assertThat(matches.skill(player)).isEqualTo(balance.casual().startSkill());
		assertThat(matches.casualWins(player)).isZero();
		String casual = ok(send("/casual", "{}", player)).get("match").asString();
		db.sql("update casual_match set build_at = now() - interval '1 second', opponent_score = -100 where outcome is null").update();
		Level level = cases.of(Mode.CASUAL).getFirst();
		JsonNode result = ok(send("/casual/" + casual + "/submit", json.writeValueAsString(level.startingDesign()), player)).get("result");
		assertThat(result.get("rating").isNull()).isTrue();
		assertThat(result.get("badge").asString()).isEqualTo("first-casual-win");
		assertThat(matches.rating(player)).isEqualTo(832);
	}

	@Test
	void nobodyElseCanSeeOrPlayTheMatch() throws Exception {
		String id = startBuilding(player);
		UUID other = account("other", true);
		refused(look("/ranked/" + id, other), 404, "no_match");
		refused(send("/ranked/" + id + "/submit", reference(), other), 404, "no_match");
		refused(send("/ranked/" + id + "/submit", reference(), null), 401, "sign_in");
		assertThat(ok(look("/ranked/" + id, player)).get("phase").asString()).isEqualTo("BUILD");
	}

	@Test
	void theBrowserCannotSendARating() throws Exception {
		String id = readyFor(-10);
		Map<String, Object> design = json.readValue(reference(), Map.class);
		design.put("rating", 3000);
		assertThat(send("/ranked/" + id + "/submit", json.writeValueAsString(design), player).getStatus()).isEqualTo(400);
		assertThat(matches.rating(player)).isEqualTo(800);
	}
}
