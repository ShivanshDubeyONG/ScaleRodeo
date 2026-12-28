package game.play;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;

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
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

import game.engine.Balance;
import game.engine.Design;
import game.problem.Cases;
import game.problem.Level;
import game.problem.Mode;
import jakarta.servlet.http.Cookie;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/** Friends, profiles, leaderboards and challenges, with real requests against real PostgreSQL. */
@SpringBootTest
@AutoConfigureMockMvc
class FriendsApiTest {

	@Autowired
	private MockMvc web;

	@Autowired
	private JdbcClient db;

	@Autowired
	private JsonMapper json;

	@Autowired
	private Cases cases;

	@Autowired
	private Balance balance;

	@Autowired
	private Matches matches;

	@Autowired
	private Attempts attempts;

	private UUID asha;

	private UUID ben;

	@BeforeEach
	void clean() {
		db.sql("truncate guest cascade").update();
		asha = account("Asha");
		ben = account("ben");
	}

	private UUID account(String name) {
		UUID guest = attempts.newGuest();
		db.sql("insert into account (guest_id, name, password) values (?, ?, 'unused')").params(guest, name).update();
		return guest;
	}

	/** Someone with an account, or a guest who is not in the account table. */
	private MockHttpServletRequestBuilder from(MockHttpServletRequestBuilder request, UUID as) {
		if (as == null) {
			return request;
		}
		boolean signedIn = db.sql("select exists (select 1 from account where guest_id = ?)").param(as).query(Boolean.class).single();
		return signedIn ? request.with(SignedIn.as(as)) : request.cookie(new Cookie(Guests.COOKIE, as.toString()));
	}

	private MockHttpServletResponse send(String path, Object body, UUID as) throws Exception {
		return web.perform(from(post("/api" + path).contentType(MediaType.APPLICATION_JSON).content(json.writeValueAsString(body)), as))
			.andReturn()
			.getResponse();
	}

	private MockHttpServletResponse look(String path, UUID as) throws Exception {
		return web.perform(from(get("/api" + path), as)).andReturn().getResponse();
	}

	private JsonNode ok(MockHttpServletResponse response) throws Exception {
		assertThat(response.getStatus()).as(response.getContentAsString()).isEqualTo(200);
		return json.readTree(response.getContentAsString());
	}

	private void refused(MockHttpServletResponse response, int status, String code) throws Exception {
		assertThat(response.getStatus()).as(response.getContentAsString()).isEqualTo(status);
		assertThat(json.readTree(response.getContentAsString()).at("/issues/0/code").asString()).isEqualTo(code);
	}

	private JsonNode ask(UUID as, String name) throws Exception {
		return ok(send("/friends", Map.of("name", name), as));
	}

	private void befriend() throws Exception {
		ask(asha, "ben");
		ask(ben, "asha");
	}

	/** "ben FRIENDS" and so on. */
	private List<String> friendsOf(UUID player) throws Exception {
		return ok(look("/friends", player)).get("players")
			.valueStream()
			.map(each -> each.get("name").asString() + " " + each.get("relation").asString())
			.toList();
	}

	/** A finished Ranked match that ends at this rating. */
	private void reach(UUID player, int rating) {
		db.sql("""
				insert into casual_match (id, guest_id, case_id, seed, build_at, ends_at, tests_left, opponent, opponent_design, opponent_score,
				    opponent_cost, mode, outcome, rating, opponent_rating, rating_change, arena, score, finished_at)
				values (?, ?, 'ranked-1', 1, now(), now(), 0, 'Mira', '{"nodes":[],"links":[]}', 40, 0, 'RANKED', 'WIN', ?, 800, ?, 1, 90, now())""")
			.params(UUID.randomUUID(), player, matches.rating(player), rating - matches.rating(player))
			.update();
	}

	private List<String> board(String which, UUID player) throws Exception {
		return ok(look("/leaderboard/" + which, player)).get("rows")
			.valueStream()
			.map(row -> row.get("place").asInt() + " " + row.get("name").asString() + " " + row.get("rating").asInt() + (row.get("you").asBoolean() ? " you" : ""))
			.toList();
	}

	private void choose(UUID player, boolean hidden, String college) {
		db.sql("update account set hidden = ?, college = ? where guest_id = ?").params(hidden, college, player).update();
	}

	private Level level(UUID match) {
		return cases.find(Mode.CASUAL, db.sql("select case_id from casual_match where id = ?").param(match).query(String.class).single()).orElseThrow();
	}

	private static Design best(Level level) {
		return level.referenceDesigns().getFirst().design();
	}

	private void skipReading(UUID match) {
		db.sql("update casual_match set build_at = now() - interval '1 second' where id = ?").param(match).update();
	}

	/** A whole Casual match with a good design. */
	private UUID playCasual(UUID player) throws Exception {
		UUID match = UUID.fromString(ok(send("/casual", Map.of(), player)).get("match").asString());
		skipReading(match);
		ok(send("/casual/" + match + "/submit", best(level(match)), player));
		return match;
	}

	private UUID accept(UUID challenge, UUID player) throws Exception {
		return UUID.fromString(ok(send("/challenge/" + challenge, Map.of(), player)).get("match").asString());
	}

	// Friends

	@Test
	void aFriendHasToSayYes() throws Exception {
		ask(asha, " BEN ");
		assertThat(friendsOf(asha)).containsExactly("ben SENT");
		assertThat(friendsOf(ben)).containsExactly("Asha RECEIVED");
		ask(asha, "ben");
		assertThat(friendsOf(asha)).as("asking twice is not a yes").containsExactly("ben SENT");
		ask(ben, "Asha");
		assertThat(friendsOf(asha)).containsExactly("ben FRIENDS");
		assertThat(friendsOf(ben)).containsExactly("Asha FRIENDS");
		ask(ben, "Asha");
		assertThat(friendsOf(ben)).containsExactly("Asha FRIENDS");
	}

	@Test
	void eitherOneCanEndIt() throws Exception {
		befriend();
		ok(send("/friends/remove", Map.of("name", "Asha"), ben));
		assertThat(friendsOf(asha)).isEmpty();
		ask(asha, "ben");
		ok(send("/friends/remove", Map.of("name", "Asha"), ben));
		assertThat(friendsOf(asha)).as("a no").isEmpty();
		ask(asha, "ben");
		ok(send("/friends/remove", Map.of("name", "ben"), asha));
		assertThat(friendsOf(ben)).as("taken back").isEmpty();
	}

	@Test
	void whoeverIsNotThereCannotBeAdded() throws Exception {
		refused(send("/friends", Map.of("name", "nobody"), asha), 404, "no_player");
		refused(send("/friends", Map.of(), asha), 404, "no_player");
		refused(send("/friends", Map.of("name", "ASHA"), asha), 409, "yourself");
		assertThat(friendsOf(asha)).isEmpty();
	}

	@Test
	void askingEachOtherAtOnceMakesFriends() throws Exception {
		for (int round = 0; round < 10; round++) {
			db.sql("delete from friend").update();
			atOnce(() -> ask(asha, "ben"), () -> ask(ben, "Asha"));
			assertThat(friendsOf(asha)).containsExactly("ben FRIENDS");
			assertThat(friendsOf(ben)).containsExactly("Asha FRIENDS");
		}
	}

	private <T> List<T> atOnce(Callable<T> one, Callable<T> two) throws Exception {
		try (ExecutorService both = Executors.newFixedThreadPool(2)) {
			List<Future<T>> answers = both.invokeAll(List.of(one, two));
			return List.of(answers.get(0).get(), answers.get(1).get());
		}
	}

	@Test
	void guestsHaveNoneOfThis() throws Exception {
		UUID guest = attempts.newGuest();
		for (String path : List.of("/friends", "/leaderboard/global", "/leaderboard/friends", "/leaderboard/college", "/players/Asha")) {
			refused(look(path, guest), 401, "sign_in");
		}
		refused(send("/friends", Map.of("name", "Asha"), guest), 401, "sign_in");
		refused(send("/friends/remove", Map.of("name", "Asha"), guest), 401, "sign_in");
		refused(send("/profile", Map.of("hidden", true), guest), 401, "sign_in");
		refused(look("/profile", guest), 401, "signed_out");
	}

	// Profiles

	@Test
	void aProfileShowsTheRatingAndTheLatestMatches() throws Exception {
		JsonNode before = ok(look("/profile", asha));
		assertThat(before.get("ranked").isNull()).as("no Ranked match yet").isTrue();
		assertThat(before.get("relation").asString()).isEqualTo("YOU");
		reach(asha, 840);
		playCasual(asha);
		JsonNode own = ok(look("/profile", asha));
		assertThat(own.at("/ranked/rating").asInt()).isEqualTo(840);
		assertThat(own.at("/ranked/arena").asInt()).isEqualTo(1);
		assertThat(own.get("recent").valueStream().map(match -> match.get("mode").asString())).containsExactly("CASUAL", "RANKED");
		assertThat(own.at("/recent/1/ratingChange").asInt()).isEqualTo(40);
		assertThat(own.at("/recent/1/score").asInt()).isEqualTo(90);
		assertThat(own.at("/recent/1/opponentScore").asInt()).isEqualTo(40);
		ok(look("/casual/" + own.at("/recent/0/id").asString(), asha));

		JsonNode shown = ok(look("/players/asha", ben));
		assertThat(shown.get("name").asString()).isEqualTo("Asha");
		assertThat(shown.get("relation").asString()).isEqualTo("NONE");
		assertThat(shown.at("/ranked/rating").asInt()).isEqualTo(840);
		assertThat(shown.get("recent").size()).isEqualTo(2);
		assertThat(shown.at("/recent/0/id").isNull()).as("the id would work as a challenge").isTrue();
		assertThat(shown.get("settings").isNull()).isTrue();
		refused(look("/players/nobody", ben), 404, "no_player");
	}

	@Test
	void aPrivateProfileIsOnlyForFriends() throws Exception {
		reach(asha, 840);
		JsonNode changed = ok(send("/profile", Map.of("hidden", true, "college", "iit-madras"), asha));
		assertThat(changed.get("hidden").asBoolean()).isTrue();
		assertThat(changed.get("college").asString()).isEqualTo("IIT Madras");
		assertThat(changed.at("/ranked/rating").asInt()).as("not from its owner").isEqualTo(840);

		String closed = look("/players/Asha", ben).getContentAsString();
		assertThat(json.readTree(closed).get("hidden").asBoolean()).isTrue();
		assertThat(closed).doesNotContain("840", "Madras", "Mira", "badges");
		ask(ben, "Asha");
		assertThat(look("/players/Asha", ben).getContentAsString()).as("asking opens nothing").doesNotContain("840", "Madras", "Mira");
		ask(asha, "ben");
		assertThat(ok(look("/players/Asha", ben)).at("/ranked/rating").asInt()).isEqualTo(840);
	}

	@Test
	void theCollegeComesFromTheList() throws Exception {
		refused(send("/profile", Map.of("hidden", false, "college", "my-own"), asha), 422, "bad_college");
		assertThat(ok(look("/profile", asha)).get("college").isNull()).isTrue();
		ok(send("/profile", Map.of("hidden", false, "college", "nit-warangal"), asha));
		assertThat(ok(look("/profile", asha)).at("/settings/college").asString()).isEqualTo("nit-warangal");
		ok(send("/profile", Map.of("hidden", false), asha));
		assertThat(ok(look("/profile", asha)).get("college").isNull()).isTrue();
	}

	// Leaderboards

	@Test
	void theBestRatingComesFirst() throws Exception {
		assertThat(board("global", asha)).as("nobody has played").isEmpty();
		reach(asha, 850);
		reach(ben, 900);
		reach(account("cleo"), 850);
		account("dev"); // has not played Ranked
		playCasual(account("eli"));
		assertThat(board("global", asha)).containsExactly("1 ben 900", "2 Asha 850 you", "2 cleo 850");
	}

	@Test
	void whoeverIsLookingIsAlwaysThere() throws Exception {
		int most = balance.social().boardRows();
		for (int i = 0; i < most + 5; i++) {
			reach(account("p" + i), 1000 + i);
		}
		reach(asha, 810);
		List<String> rows = board("global", asha);
		assertThat(rows).hasSize(most + 1);
		assertThat(rows.getLast()).isEqualTo((most + 6) + " Asha 810 you");
		assertThat(board("global", ben)).hasSize(most);
	}

	@Test
	void aPrivatePlayerIsOnlyOnTheBoardOfFriends() throws Exception {
		reach(asha, 850);
		reach(ben, 900);
		reach(account("cleo"), 950);
		choose(ben, true, "iit-delhi");
		choose(asha, false, "iit-delhi");
		befriend();
		assertThat(board("global", asha)).containsExactly("1 cleo 950", "2 Asha 850 you");
		assertThat(board("college", asha)).containsExactly("1 Asha 850 you");
		assertThat(board("friends", asha)).containsExactly("1 ben 900", "2 Asha 850 you");
		assertThat(board("friends", ben)).containsExactly("1 ben 900 you", "2 Asha 850");
		assertThat(ok(look("/leaderboard/global", ben)).get("hidden").asBoolean()).isTrue();
	}

	@Test
	void aRequestIsNotAFriendYet() throws Exception {
		reach(asha, 850);
		reach(ben, 900);
		ask(asha, "ben");
		assertThat(board("friends", asha)).containsExactly("1 Asha 850 you");
		assertThat(ok(look("/friends", asha)).at("/players/0/rating").isNull()).isTrue();
		ask(ben, "Asha");
		assertThat(ok(look("/friends", asha)).at("/players/0/rating").asInt()).isEqualTo(900);
	}

	@Test
	void theCollegeBoardIsAboutOneCollege() throws Exception {
		reach(asha, 850);
		reach(ben, 900);
		assertThat(board("college", asha)).as("none chosen").isEmpty();
		choose(asha, false, "iit-delhi");
		choose(ben, false, "iit-bombay");
		assertThat(board("college", asha)).containsExactly("1 Asha 850 you");
		choose(ben, false, "iit-delhi");
		assertThat(board("college", asha)).containsExactly("1 ben 900", "2 Asha 850 you");
		assertThat(ok(look("/leaderboard/college", asha)).get("college").asString()).isEqualTo("IIT Delhi");
	}

	@Test
	void stayingAwayFromALostMatchKeepsNobodyUp() throws Exception {
		reach(ben, 900);
		db.sql("""
				insert into casual_match (id, guest_id, case_id, seed, build_at, ends_at, tests_left, opponent, opponent_design, opponent_score,
				    opponent_cost, mode, rating, opponent_rating, arena)
				values (?, ?, 'ranked-1', 1, now() - interval '9 minutes', now() - interval '1 second', 2, 'Mira', '{"nodes":[],"links":[]}', 0, 0,
				    'RANKED', 900, 900, 1)""").params(UUID.randomUUID(), ben).update();
		assertThat(board("global", asha)).containsExactly("1 ben 876");
	}

	// Challenges

	@Test
	void aChallengeIsTheSameMatchAgain() throws Exception {
		UUID first = playCasual(asha);
		JsonNode invitation = ok(look("/challenge/" + first, ben));
		assertThat(invitation.get("from").asString()).isEqualTo("Asha");
		assertThat(invitation.get("yours").asBoolean()).isFalse();
		assertThat(invitation.get("played").isNull()).isTrue();

		UUID second = accept(first, ben);
		assertThat(db.sql("""
				select a.case_id = b.case_id and a.seed = b.seed and a.design = b.opponent_design and a.score = b.opponent_score
				    and a.cost = b.opponent_cost and b.bot_tries is null
				from casual_match a join casual_match b on b.saved_from = a.id where b.id = ?""").param(second).query(Boolean.class).single()).isTrue();
		String shown = look("/casual/" + second, ben).getContentAsString();
		assertThat(json.readTree(shown).at("/opponent/name").asString()).isEqualTo("Asha");
		assertThat(json.readTree(shown).at("/opponent/status").asString()).isEqualTo("DONE");
		assertThat(shown).doesNotContain("opponentDesign", "opponentScore", "savedFrom", "seed", "lesson", "referenceDesigns", "failures");

		skipReading(second);
		JsonNode result = ok(send("/casual/" + second + "/submit", best(level(second)), ben)).get("result");
		assertThat(result.get("outcome").asString()).as("the same design").isEqualTo("DRAW");
		assertThat(result.get("rating").isNull()).isTrue();

		JsonNode answers = ok(look("/challenge/" + first, asha));
		assertThat(answers.get("yours").asBoolean()).isTrue();
		assertThat(answers.at("/answers/0/name").asString()).isEqualTo("ben");
		assertThat(answers.at("/answers/0/outcome").asString()).isEqualTo("DRAW");
		assertThat(ok(look("/challenge/" + first, account("cleo"))).get("answers").size()).as("only for its maker").isZero();
	}

	@Test
	void guestsCanPlayOneToo() throws Exception {
		UUID guest = attempts.newGuest();
		UUID first = playCasual(guest);
		assertThat(ok(look("/challenge/" + first, null)).get("from").isNull()).isTrue();
		UUID friend = attempts.newGuest();
		UUID second = accept(first, friend);
		assertThat(ok(look("/casual/" + second, friend)).at("/opponent/name").asString()).isEqualTo("A friend");
		MockHttpServletResponse brandNew = send("/challenge/" + first, Map.of(), null);
		assertThat(ok(brandNew).get("match").asString()).isNotEmpty();
		assertThat(brandNew.getCookie(Guests.COOKIE)).isNotNull();
	}

	@Test
	void winningOneChangesNothingElse() throws Exception {
		UUID first = playCasual(asha);
		UUID second = accept(first, ben);
		skipReading(second);
		db.sql("update casual_match set opponent_score = -100 where id = ?").param(second).update();
		JsonNode result = ok(send("/casual/" + second + "/submit", best(level(second)), ben)).get("result");
		assertThat(result.get("outcome").asString()).isEqualTo("WIN");
		assertThat(result.get("badge").isNull()).isTrue();
		assertThat(matches.skill(ben)).isEqualTo(balance.casual().startSkill());
		assertThat(matches.casualWins(ben)).isZero();
		assertThat(matches.rating(ben)).isEqualTo(balance.ranked().startRating());

		UUID third = UUID.fromString(ok(send("/casual", Map.of(), ben)).get("match").asString());
		skipReading(third);
		db.sql("update casual_match set opponent_score = -100 where id = ?").param(third).update();
		JsonNode usual = ok(send("/casual/" + third + "/submit", best(level(third)), ben)).get("result");
		assertThat(usual.get("badge").asString()).as("the first win that counts").isEqualTo("first-casual-win");
		assertThat(matches.skill(ben)).isGreaterThan(balance.casual().startSkill());
	}

	@Test
	void eachPlayerHasOneTry() throws Exception {
		UUID first = playCasual(asha);
		refused(send("/challenge/" + first, Map.of(), asha), 409, "yours");
		List<UUID> twice = atOnce(() -> accept(first, ben), () -> accept(first, ben));
		assertThat(twice.get(0)).isEqualTo(twice.get(1));
		assertThat(accept(first, ben)).as("coming back to it").isEqualTo(twice.get(0));
		db.sql("update casual_match set ends_at = now() - interval '1 second' where id = ?").param(twice.get(0)).update();
		refused(send("/challenge/" + first, Map.of(), ben), 409, "played");
		assertThat(ok(look("/challenge/" + first, ben)).get("played").asString()).isEqualTo(twice.get(0).toString());
		JsonNode late = ok(look("/challenge/" + first, asha)).at("/answers/0");
		assertThat(late.get("outcome").asString()).isEqualTo("LOSS");
		assertThat(late.get("score").isNull()).isTrue();
	}

	@Test
	void anotherMatchComesFirst() throws Exception {
		UUID first = playCasual(asha);
		ok(send("/casual", Map.of(), ben));
		refused(send("/challenge/" + first, Map.of(), ben), 409, "in_match");
	}

	@Test
	void onlyAFinishedCasualDesignIsAChallenge() throws Exception {
		refused(look("/challenge/" + UUID.randomUUID(), ben), 404, "no_challenge");
		UUID open = UUID.fromString(ok(send("/casual", Map.of(), asha)).get("match").asString());
		refused(look("/challenge/" + open, ben), 404, "no_challenge");
		refused(send("/challenge/" + open, Map.of(), ben), 404, "no_challenge");
		db.sql("update casual_match set ends_at = now() - interval '1 second' where id = ?").param(open).update();
		ok(look("/casual/" + open, asha));
		refused(look("/challenge/" + open, ben), 404, "no_challenge");
		UUID done = playCasual(asha);
		db.sql("update casual_match set mode = 'RANKED' where id = ?").param(done).update();
		refused(send("/challenge/" + done, Map.of(), ben), 404, "no_challenge");
		db.sql("update casual_match set mode = 'CASUAL', case_id = 'gone' where id = ?").param(done).update();
		refused(send("/challenge/" + done, Map.of(), ben), 404, "no_challenge");
	}

	@Test
	void aFriendFindsItOnTheirList() throws Exception {
		UUID match = playCasual(asha);
		refused(send("/challenge/" + match + "/send", Map.of("name", "ben"), asha), 409, "not_friends");
		befriend();
		refused(send("/challenge/" + match + "/send", Map.of("name", "Asha"), ben), 409, "not_yours");
		refused(send("/challenge/" + match + "/send", Map.of("name", "ben"), null), 401, "sign_in");
		ok(send("/challenge/" + match + "/send", Map.of("name", "ben"), asha));
		ok(send("/challenge/" + match + "/send", Map.of("name", "ben"), asha));
		JsonNode waiting = ok(look("/friends", ben)).get("challenges");
		assertThat(waiting.size()).isEqualTo(1);
		assertThat(waiting.at("/0/match").asString()).isEqualTo(match.toString());
		assertThat(waiting.at("/0/from").asString()).isEqualTo("Asha");
		assertThat(ok(look("/friends", asha)).get("challenges").size()).isZero();

		ok(send("/friends/remove", Map.of("name", "ben"), asha));
		assertThat(ok(look("/friends", ben)).get("challenges").size()).as("no longer friends").isZero();
		befriend();
		accept(match, ben);
		assertThat(ok(look("/friends", ben)).get("challenges").size()).as("taken up").isZero();
	}
}
