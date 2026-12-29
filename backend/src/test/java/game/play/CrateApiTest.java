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
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

import game.engine.Design;
import game.engine.Design.Link;
import game.engine.Design.Node;
import game.engine.Engine;
import game.engine.Result;
import game.engine.Result.Score;
import game.problem.Cases;
import game.problem.Level;
import game.problem.Mode;
import jakarta.servlet.http.Cookie;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/** The Supply Crate and Big Cache, with real requests against real PostgreSQL. */
@SpringBootTest
@AutoConfigureMockMvc
class CrateApiTest {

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
	private Matches matches;

	@Autowired
	private Attempts attempts;

	private UUID guest;

	private UUID asha;

	@BeforeEach
	void clean() {
		db.sql("truncate guest cascade").update();
		guest = attempts.newGuest();
		asha = account("Asha");
	}

	/** An account that may play Ranked. */
	private UUID account(String name) {
		UUID player = attempts.newGuest();
		db.sql("insert into account (guest_id, name, password) values (?, ?, 'unused')").params(player, name).update();
		clearLevelFive(player);
		return player;
	}

	private void clearLevelFive(UUID player) {
		attempts.save(player, "solo-5", cases.of(Mode.RANKED).getFirst().startingDesign(), new Score(50, 1, 0, 0, 0));
	}

	/** Someone with an account, or a guest who is not in the account table. */
	private MockHttpServletRequestBuilder from(MockHttpServletRequestBuilder request, UUID as) {
		boolean signedIn = db.sql("select exists (select 1 from account where guest_id = ?)").param(as).query(Boolean.class).single();
		return signedIn ? request.with(SignedIn.as(as)) : request.cookie(new Cookie(Guests.COOKIE, as.toString()));
	}

	private MockHttpServletResponse send(String path, Object body, UUID as) throws Exception {
		MockHttpServletResponse response = web
			.perform(from(post("/api" + path).contentType(MediaType.APPLICATION_JSON).content(json.writeValueAsString(body)), as))
			.andReturn()
			.getResponse();
		if (!path.endsWith("/submit") || !response.getContentAsString().contains("\"phase\":\"QUICK\"")) {
			return response;
		}
		// A bot was close enough for quick-fire. Its time runs out here, because these tests are about crates.
		db.sql("update casual_match set quick_at = now() - interval '1 hour' where outcome is null").update();
		return web.perform(from(get("/api" + path.substring(0, path.lastIndexOf('/'))), as)).andReturn().getResponse();
	}

	private JsonNode look(String path, UUID as) throws Exception {
		return ok(web.perform(from(get("/api" + path), as)).andReturn().getResponse());
	}

	private JsonNode ok(MockHttpServletResponse response) throws Exception {
		assertThat(response.getStatus()).as(response.getContentAsString()).isEqualTo(200);
		return json.readTree(response.getContentAsString());
	}

	private void refused(MockHttpServletResponse response, int status, String code) throws Exception {
		assertThat(response.getStatus()).as(response.getContentAsString()).isEqualTo(status);
		assertThat(json.readTree(response.getContentAsString()).at("/issues/0/code").asString()).isEqualTo(code);
	}

	/** Statuses of the same request sent eight times at once. */
	private List<Integer> atOnce(String path, Object body, UUID as) throws Exception {
		List<Callable<Integer>> all = new ArrayList<>();
		for (int i = 0; i < 8; i++) {
			all.add(() -> send(path, body, as).getStatus());
		}
		try (ExecutorService threads = Executors.newFixedThreadPool(all.size())) {
			List<Integer> statuses = new ArrayList<>();
			for (Future<Integer> each : threads.invokeAll(all)) {
				statuses.add(each.get());
			}
			return statuses;
		}
	}

	private int crates() {
		return db.sql("select count(*) from supply_crate").query(Integer.class).single();
	}

	private Design reference(String match) {
		var row = db.sql("select mode, case_id from casual_match where id = ?::uuid").param(id(match)).query().singleRow();
		return cases.find(Mode.valueOf((String) row.get("mode")), (String) row.get("case_id")).orElseThrow().referenceDesigns().getFirst().design();
	}

	/** A match has the address "/casual/id". */
	private static String id(String match) {
		return match.substring(match.lastIndexOf('/') + 1);
	}

	/** Starts a match and goes to its building phase, against an opponent with this score. */
	private String build(String mode, UUID as, int theirScore) throws Exception {
		String match = "/" + mode + "/" + ok(send("/" + mode, Map.of(), as)).get("match").asString();
		db.sql("update casual_match set pick_at = null, build_at = now() - interval '1 second', opponent_score = ? where id = ?::uuid")
			.params(theirScore, id(match))
			.update();
		return match;
	}

	private String win(String mode, UUID as) throws Exception {
		String match = build(mode, as, -100);
		assertThat(ok(send(match + "/submit", reference(match), as)).at("/result/outcome").asString()).isEqualTo("WIN");
		return match;
	}

	private void own(UUID player) throws Exception {
		ok(send(win("casual", player) + "/crate", Map.of(), player));
	}

	/** A finished match, written as the version before crates did. */
	private void before(UUID player, String mode, String caseId, String outcome, Integer rating) {
		db.sql("""
				insert into casual_match (id, guest_id, case_id, seed, build_at, ends_at, tests_left, opponent, opponent_design, opponent_score,
				    opponent_cost, mode, outcome, rating, opponent_rating, rating_change, arena, finished_at)
				values (?, ?, ?, 1, now(), now(), 0, 'Mira', '{"nodes":[],"links":[]}', 0, 0, ?, ?, ?, ?, ?, ?, now())""")
			.params(UUID.randomUUID(), player, caseId, mode, outcome, rating, rating, rating == null ? 0 : rating - matches.rating(player),
					rating == null ? null : 3)
			.update();
	}

	/** In Arena 3, in the case that needs room, with picking just begun. */
	private String startPicking(UUID player) throws Exception {
		before(player, "RANKED", "ranked-5", "DRAW", 1100);
		String match = "/ranked/" + ok(send("/ranked", Map.of(), player)).get("match").asString();
		assertThat(look(match, player).at("/problem/id").asString()).isEqualTo("ranked-6");
		pass(match, 31);
		return match;
	}

	private void pass(String match, int seconds) {
		db.sql("""
				update casual_match set pick_at = pick_at - make_interval(secs => ?), build_at = build_at - make_interval(secs => ?),
				    ends_at = ends_at - make_interval(secs => ?) where id = ?::uuid""")
			.params(seconds, seconds, seconds, id(match))
			.update();
	}

	private MockHttpServletResponse pick(String match, UUID as, String... picks) throws Exception {
		return send(match + "/pick", Map.of("picks", List.of(picks)), as);
	}

	private static List<String> strings(JsonNode list) {
		return list.valueStream().map(JsonNode::asString).toList();
	}

	private static List<String> types(JsonNode offered) {
		return offered.valueStream().map(part -> part.get("type").asString()).toList();
	}

	/** One load balancer, some servers, one database and this many caches of one kind. */
	private static Design cached(String cache, int caches) {
		List<Node> nodes = new ArrayList<>(List.of(new Node("load-balancer-1", "load-balancer"), new Node("database-1", "database")));
		List<Link> links = new ArrayList<>(List.of(new Link("users", "load-balancer-1")));
		for (int number = 1; number <= caches; number++) {
			nodes.add(new Node(cache + "-" + number, cache));
		}
		for (int server = 1; server <= 3; server++) {
			String id = "app-server-" + server;
			nodes.add(new Node(id, "app-server"));
			links.add(new Link("load-balancer-1", id));
			links.add(new Link(id, "database-1"));
			for (int number = 1; number <= caches; number++) {
				links.add(new Link(id, cache + "-" + number));
			}
		}
		return new Design(nodes, links);
	}

	@Test
	void theFirstWinEarnsOneCrateAndNoOtherWinDoes() throws Exception {
		String match = win("casual", guest);
		JsonNode crate = look(match, guest).at("/result/crate");
		assertThat(crate.isObject()).isTrue();
		assertThat(crate.get("variant").isNull()).as("it is closed").isTrue();
		refused(send(match + "/submit", reference(match), guest), 409, "over");
		assertThat(look(match, guest).at("/result/crate")).as("after a refresh").isEqualTo(crate);

		String second = win("casual", guest);
		assertThat(look(second, guest).at("/result/crate").isNull()).isTrue();
		refused(send(second + "/crate", Map.of(), guest), 409, "no_crate");
		assertThat(crates()).isEqualTo(1);
		assertThat(look(match, guest).at("/result/crate")).as("the first one still has it").isEqualTo(crate);
	}

	@Test
	void openingItUnlocksBigCacheHoweverOften() throws Exception {
		String match = win("casual", guest);
		JsonNode opened = ok(send(match + "/crate", Map.of(), guest)).at("/result/crate");
		assertThat(opened.at("/variant/part/type").asString()).isEqualTo("big-cache");
		assertThat(opened.at("/variant/insteadOf").asString()).isEqualTo("cache");
		Object when = db.sql("select opened_at from supply_crate").query().singleValue();
		assertThat(atOnce(match + "/crate", Map.of(), guest)).containsOnly(200);
		assertThat(db.sql("select opened_at from supply_crate").query().singleValue()).isEqualTo(when);
		assertThat(look(match, guest).at("/result/crate")).isEqualTo(opened);
	}

	@Test
	void eightSubmitsAtOnceEarnOneCrate() throws Exception {
		String match = build("casual", guest, -100);
		assertThat(atOnce(match + "/submit", reference(match), guest)).containsOnlyOnce(200).allMatch(status -> status == 200 || status == 409);
		assertThat(crates()).isEqualTo(1);
		assertThat(atOnce(match + "/crate", Map.of(), guest)).containsOnly(200);
		assertThat(crates()).isEqualTo(1);
	}

	@Test
	void lossesDrawsAndLateMatchesEarnNothing() throws Exception {
		String lost = build("casual", guest, 200);
		assertThat(ok(send(lost + "/submit", reference(lost), guest)).at("/result/outcome").asString()).isEqualTo("LOSS");

		String even = build("casual", guest, 0);
		Design design = reference(even);
		var row = db.sql("select case_id, seed from casual_match where id = ?::uuid").param(id(even)).query().singleRow();
		Result own = engine.run(design, cases.find(Mode.CASUAL, (String) row.get("case_id")).orElseThrow().complete(), (Long) row.get("seed"));
		db.sql("update casual_match set opponent_cost = ?, opponent_score = ?, kind = 'SAVED' where id = ?::uuid")
			.params(own.overall().cost(), own.score().total(), id(even))
			.update();
		assertThat(ok(send(even + "/submit", design, guest)).at("/result/outcome").asString()).isEqualTo("DRAW");

		String late = build("casual", guest, -100);
		db.sql("update casual_match set ends_at = now() - interval '1 second' where id = ?::uuid").param(id(late)).update();
		assertThat(look(late, guest).at("/result/outcome").asString()).isEqualTo("LOSS");
		for (String match : List.of(lost, even, late)) {
			assertThat(look(match, guest).at("/result/crate").isNull()).isTrue();
			refused(send(match + "/crate", Map.of(), guest), 409, "no_crate");
		}
		assertThat(crates()).isZero();
	}

	@Test
	void aWinFromBeforeEarnsNothingButTheNextOneDoes() throws Exception {
		before(asha, "CASUAL", "casual-1", "WIN", null);
		before(asha, "RANKED", "ranked-1", "WIN", 832);
		String old = "/casual/" + db.sql("select id::text from casual_match where mode = 'CASUAL'").query(String.class).single();
		assertThat(look("/casual", asha).get("crate").isNull()).isTrue();
		refused(send(old + "/crate", Map.of(), asha), 409, "no_crate");
		assertThat(crates()).isZero();
		String next = win("ranked", asha);
		assertThat(look(next, asha).at("/result/crate").isObject()).isTrue();
		assertThat(crates()).isEqualTo(1);
	}

	@Test
	void aChallengeEarnsNothing() throws Exception {
		String theirs = win("casual", asha);
		String match = "/casual/" + ok(send("/challenge/" + id(theirs), Map.of(), guest)).get("match").asString();
		db.sql("update casual_match set build_at = now() - interval '1 second', opponent_score = -100 where id = ?::uuid").param(id(match)).update();
		JsonNode result = ok(send(match + "/submit", reference(match), guest)).get("result");
		assertThat(result.get("outcome").asString()).isEqualTo("WIN");
		assertThat(result.get("crate").isNull()).isTrue();
		assertThat(db.sql("select count(*) from supply_crate where guest_id = ?").param(guest).query(Integer.class).single()).isZero();
	}

	@Test
	void theLobbyRemembersAClosedCrate() throws Exception {
		assertThat(look("/casual", asha).get("crate").isNull()).isTrue();
		String match = win("casual", asha);
		for (String mode : List.of("/casual", "/ranked")) {
			assertThat(look(mode, asha).at("/crate/match").asString()).isEqualTo(id(match));
			assertThat(look(mode, asha).at("/crate/mode").asString()).isEqualTo("CASUAL");
		}
		ok(send(match + "/crate", Map.of(), asha));
		assertThat(look("/casual", asha).get("crate").isNull()).isTrue();
	}

	@Test
	void nobodyElseCanOpenIt() throws Exception {
		String match = win("casual", asha);
		refused(send(match + "/crate", Map.of(), guest), 404, "no_match");
		refused(send(match + "/crate", Map.of(), account("ben")), 404, "no_match");
		refused(send("/casual/" + UUID.randomUUID() + "/crate", Map.of(), asha), 404, "no_match");
		assertThat(send("/ranked/" + id(match) + "/crate", Map.of(), guest).getStatus()).isEqualTo(401);
		assertThat(look(match, asha).at("/result/crate/variant").isNull()).isTrue();
	}

	@Test
	void aGuestWhoSignsUpKeepsItAndCannotEarnAnother() throws Exception {
		String match = win("casual", guest);
		ok(send("/account/sign-up", Map.of("name", "newcomer", "password", "long enough 1"), guest));
		assertThat(db.sql("select guest_id from account where name = 'newcomer'").query(UUID.class).single()).isEqualTo(guest);
		assertThat(look("/casual", guest).at("/crate/match").asString()).as("still closed").isEqualTo(id(match));
		assertThat(ok(send(match + "/crate", Map.of(), guest)).at("/result/crate/variant/part/type").asString()).isEqualTo("big-cache");
		clearLevelFive(guest);
		for (String mode : List.of("casual", "ranked")) {
			assertThat(look(win(mode, guest), guest).at("/result/crate").isNull()).isTrue();
		}
		assertThat(crates()).isEqualTo(1);
		ok(pick(startPicking(guest), guest, "big-cache"));
	}

	@Test
	void bothPlayersPickFromTheSamePartsAndOnlyAnOwnerSeesTheVariant() throws Exception {
		UUID ben = account("ben");
		own(ben);
		JsonNode with = look(startPicking(ben), ben).get("picking");
		JsonNode without = look(startPicking(asha), asha).get("picking");
		assertThat(strings(with.get("from"))).isEqualTo(strings(without.get("from"))).contains("cache").doesNotContain("big-cache");
		assertThat(without.get("variant").isNull()).isTrue();
		assertThat(with.at("/variant/part/type").asString()).isEqualTo("big-cache");
		assertThat(with.at("/variant/part/cost").asInt()).isGreaterThan(50);
	}

	@Test
	void onlyWhoeverOpenedTheCrateCanPickBigCache() throws Exception {
		String match = startPicking(asha);
		refused(pick(match, asha, "big-cache"), 422, "not_owned");
		ok(pick(match, asha, "cache", "load-balancer"));
		pass(match, 31);
		assertThat(types(look(match, asha).at("/problem/offered"))).contains("cache").doesNotContain("big-cache");
		for (String what : List.of("/test", "/submit")) {
			refused(send(match + what, cached("big-cache", 1), asha), 422, "not_available");
		}
		db.sql("update casual_match set ends_at = now() - interval '1 second' where outcome is null").update();

		win("casual", asha); // the crate stays closed
		match = startPicking(asha);
		refused(pick(match, asha, "big-cache"), 422, "not_owned");
	}

	@Test
	void theChoiceSurvivesAReloadAndCanBeChangedUntilBuildingStarts() throws Exception {
		own(asha);
		String match = startPicking(asha);
		refused(pick(match, asha, "cache", "big-cache"), 422, "bad_picks");
		ok(pick(match, asha, "cache", "load-balancer"));
		assertThat(strings(look(match, asha).at("/picking/picks"))).containsExactly("cache", "load-balancer");
		ok(pick(match, asha, "big-cache", "load-balancer"));
		for (int i = 0; i < 3; i++) {
			assertThat(strings(look(match, asha).at("/picking/picks"))).containsExactly("big-cache", "load-balancer");
		}
		pass(match, 31);
		for (int i = 0; i < 3; i++) {
			JsonNode building = look(match, asha);
			assertThat(strings(building.at("/picking/picks"))).startsWith("big-cache", "load-balancer").hasSize(4).doesNotContain("cache");
			assertThat(types(building.at("/problem/offered"))).contains("big-cache").doesNotContain("cache");
		}
		refused(pick(match, asha, "cache"), 409, "picks_final");
		refused(send(match + "/submit", cached("cache", 1), asha), 422, "not_available");
	}

	@Test
	void theMissingPicksNeverAddASecondKindOfCache() throws Exception {
		own(asha);
		String match = startPicking(asha);
		ok(pick(match, asha, "big-cache"));
		pass(match, 31);
		for (long seed = 0; seed < 40; seed++) {
			db.sql("update casual_match set seed = ? where id = ?::uuid").params(seed, id(match)).update();
			assertThat(strings(look(match, asha).at("/picking/picks"))).hasSize(4).doesNotHaveDuplicates().startsWith("big-cache").doesNotContain("cache");
		}
	}

	@Test
	void bigCacheCountsForTheBudgetAndHelpsHere() throws Exception {
		own(asha);
		String match = startPicking(asha);
		ok(pick(match, asha, "big-cache", "load-balancer", "read-replica", "cdn"));
		pass(match, 31);
		refused(send(match + "/submit", cached("big-cache", 2), asha), 422, "over_budget");
		assertThat(look(match, asha).get("testsLeft").asInt()).isEqualTo(2);
		JsonNode with = ok(send(match + "/submit", cached("big-cache", 1), asha));
		assertThat(with.at("/result/you/score/total").asInt()).isGreaterThanOrEqualTo(95);
		assertThat(with.at("/result/source/url").asString()).startsWith("https://grafana.com/");
		assertThat(types(with.at("/problem/offered"))).as("the page draws it").contains("big-cache", "cache");

		UUID ben = account("ben");
		match = startPicking(ben);
		ok(pick(match, ben, "cache", "load-balancer", "read-replica", "cdn"));
		pass(match, 31);
		assertThat(ok(send(match + "/submit", cached("cache", 1), ben)).at("/result/you/score/total").asInt()).isLessThan(80);
	}

	@Test
	void aSavedDesignWithBigCacheIsAnOpponentForEveryone() throws Exception {
		own(asha);
		String theirs = startPicking(asha);
		ok(pick(theirs, asha, "big-cache", "load-balancer"));
		pass(theirs, 31);
		ok(send(theirs + "/submit", cached("big-cache", 1), asha));

		UUID ben = account("ben");
		String match = startPicking(ben);
		JsonNode picking = look(match, ben);
		assertThat(picking.at("/opponent/name").asString()).isEqualTo("Asha");
		assertThat(types(picking.at("/problem/offered"))).as("nothing gives it away").doesNotContain("big-cache");
		db.sql("update casual_match set ends_at = now() - interval '1 second' where outcome is null").update();
		JsonNode over = look(match, ben);
		assertThat(over.at("/result/opponent/design")).isEqualTo(json.valueToTree(cached("big-cache", 1)));
		assertThat(over.at("/result/opponent/score/total").asInt()).isGreaterThanOrEqualTo(95);
		assertThat(types(over.at("/problem/offered"))).contains("big-cache");
	}

	@Test
	void otherModesDoNotHaveIt() throws Exception {
		own(asha);
		String casual = build("casual", asha, 0);
		assertThat(types(look(casual, asha).at("/problem/offered"))).doesNotContain("big-cache");
		assertThat(send(casual + "/submit", cached("big-cache", 1), asha).getStatus()).isEqualTo(422);
		assertThat(send("/levels/solo-3/submit", cached("big-cache", 1), asha).getStatus()).isEqualTo(422);
	}
}
