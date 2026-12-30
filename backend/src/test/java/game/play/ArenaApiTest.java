package game.play;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;

import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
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

import game.engine.Attacks;
import game.engine.Balance;
import game.engine.Design;
import game.engine.Design.Link;
import game.engine.Design.Node;
import game.engine.Result.Score;
import game.problem.Cases;
import game.problem.Level;
import game.problem.Mode;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/** Moving between arenas, and matches in Arenas 2 and 3, with real requests against real PostgreSQL. */
@SpringBootTest
@AutoConfigureMockMvc
class ArenaApiTest {

	private static final List<String> GATEWAY = List.of("api-gateway", "nosql-database", "cache", "cdn");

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

	@Autowired
	private Attacks attacks;

	private UUID player;

	@BeforeEach
	void clean() {
		db.sql("truncate daily_answer, casual_match, attempt, account, guest cascade").update();
		player = account("first");
	}

	private UUID account(String name) {
		UUID guest = attempts.newGuest();
		db.sql("insert into account (guest_id, name, password) values (?, ?, 'unused')").params(guest, name).update();
		attempts.save(guest, "solo-5", level(1).startingDesign(), new Score(50, 1, 0, 0, 0));
		return guest;
	}

	/** The first case of an arena. */
	private Level level(int arena) {
		return cases.of(Mode.RANKED).stream().filter(level -> level.chapter() == arena).findFirst().orElseThrow();
	}

	/** Gives the player a finished match that ends at this rating. A null arena is how matches from before there were several look. */
	private void reach(UUID guest, int rating, Integer arena) {
		db.sql("""
				insert into casual_match (id, guest_id, case_id, seed, build_at, ends_at, tests_left, opponent, opponent_design, opponent_score,
				    opponent_cost, mode, outcome, rating, opponent_rating, rating_change, arena, finished_at)
				values (?, ?, 'ranked-1', 1, now(), now(), 0, 'Mira', '{"nodes":[],"links":[]}', 0, 0, 'RANKED', 'DRAW', ?, ?, ?, ?, now())""")
			.params(UUID.randomUUID(), guest, matches.rating(guest), 800, rating - matches.rating(guest), arena)
			.update();
	}

	/** A bot may be close enough for quick-fire. Then its time runs out here, because these tests are about the match before it. */
	private MockHttpServletResponse send(String path, Object body, UUID as) throws Exception {
		MockHttpServletResponse response = web
			.perform(post("/api/ranked" + path).contentType(MediaType.APPLICATION_JSON).content(json.writeValueAsString(body)).with(SignedIn.as(as)))
			.andReturn()
			.getResponse();
		if (!response.getContentAsString().contains("\"phase\":\"QUICK\"")) {
			return response;
		}
		db.sql("update casual_match set quick_at = now() - interval '1 hour' where outcome is null").update();
		return web.perform(get("/api/ranked/" + json.readTree(response.getContentAsString()).get("id").asString()).with(SignedIn.as(as))).andReturn().getResponse();
	}

	private JsonNode look(String path, UUID as) throws Exception {
		return ok(web.perform(get("/api/ranked" + path).with(SignedIn.as(as))).andReturn().getResponse());
	}

	private JsonNode ok(MockHttpServletResponse response) throws Exception {
		assertThat(response.getStatus()).as(response.getContentAsString()).isEqualTo(200);
		return json.readTree(response.getContentAsString());
	}

	private void refused(MockHttpServletResponse response, int status, String code) throws Exception {
		assertThat(response.getStatus()).as(response.getContentAsString()).isEqualTo(status);
		assertThat(json.readTree(response.getContentAsString()).at("/issues/0/code").asString()).isEqualTo(code);
	}

	private String start(UUID as) throws Exception {
		return "/" + ok(send("", Map.of(), as)).get("match").asString();
	}

	/** Lets this much of the match go by. */
	private void pass(String match, int seconds) {
		db.sql("""
				update casual_match set pick_at = pick_at - make_interval(secs => ?), build_at = build_at - make_interval(secs => ?),
				    ends_at = ends_at - make_interval(secs => ?) where id = ?::uuid""")
			.params(seconds, seconds, seconds, match.substring(1))
			.update();
	}

	private JsonNode pick(String match, List<String> picks) throws Exception {
		return ok(send(match + "/pick", Map.of("picks", picks), player));
	}

	private static List<String> strings(JsonNode list) {
		return list.valueStream().map(JsonNode::asString).toList();
	}

	private int arena(UUID guest) throws Exception {
		return look("", guest).at("/standing/arena").asInt();
	}

	/** In Arena 3, reading is over and picking has begun. */
	private String startPicking() throws Exception {
		reach(player, 1050, 3);
		String match = start(player);
		pass(match, 31);
		return match;
	}

	@Test
	void arenasOpenOnTheirLines() throws Exception {
		for (int[] each : new int[][] { { 899, 1, 180 }, { 900, 2, 300 }, { 1049, 2, 300 }, { 1050, 3, 420 }, { 1199, 3, 420 }, { 1200, 4, 480 },
				{ 1349, 4, 480 }, { 1350, 5, 600 }, { 1549, 5, 600 }, { 1550, 6, 900 }, { 1749, 6, 900 }, { 1750, 7, 1200 }, { 2400, 7, 1200 } }) {
			UUID guest = account("at" + each[0]);
			reach(guest, each[0], 1);
			JsonNode lobby = look("", guest);
			assertThat(lobby.at("/standing/arena").asInt()).as("%d", each[0]).isEqualTo(each[1]);
			assertThat(lobby.get("buildSeconds").asInt()).isEqualTo(each[2]);
			JsonNode match = look(start(guest), guest);
			assertThat(match.get("arena").asInt()).isEqualTo(each[1]);
			assertThat(match.at("/problem/id").asString()).isEqualTo(cases.of(Mode.RANKED).stream().filter(level -> level.chapter() == each[1])
				.skip(each[1] == 1 ? 1 : 0).findFirst().orElseThrow().id()); // it has had the first of Arena 1
		}
	}

	@Test
	void arenasAreLeftFiftyPointsBelowTheirLines() throws Exception {
		for (int[] each : new int[][] { { 899, 2, 2 }, { 851, 2, 2 }, { 850, 2, 1 }, { 1049, 3, 3 }, { 1001, 3, 3 }, { 1000, 3, 2 }, { 1151, 4, 4 }, { 1150, 4, 3 },
				{ 1301, 5, 5 }, { 1300, 5, 4 }, { 1501, 6, 6 }, { 1500, 6, 5 }, { 1701, 7, 7 }, { 1700, 7, 6 }, { 1150, 7, 3 } }) {
			UUID guest = account("from" + each[1] + "at" + each[0]);
			reach(guest, each[0], each[1]);
			assertThat(arena(guest)).as("%d in arena %d", each[0], each[1]).isEqualTo(each[2]);
			assertThat(look(start(guest), guest).get("arena").asInt()).isEqualTo(each[2]);
		}
	}

	@Test
	void whoeverDroppedNeedsTheWholeLineAgain() throws Exception {
		reach(player, 850, 2);
		String match = start(player);
		db.sql("update casual_match set outcome = 'WIN', rating_change = 49, finished_at = now() where id = ?::uuid").param(match.substring(1)).update();
		assertThat(matches.rating(player)).isEqualTo(899);
		assertThat(arena(player)).isEqualTo(1);
		reach(player, 900, 1);
		assertThat(arena(player)).isEqualTo(2);
	}

	@Test
	void aMatchSaysWhenItMovesThePlayerToAnotherArena() throws Exception {
		reach(player, 880, 1);
		String match = start(player);
		pass(match, 31);
		db.sql("update casual_match set opponent_score = -100, opponent_rating = 880 where outcome is null").update();
		JsonNode up = ok(send(match + "/submit", level(1).startingDesign(), player)).at("/result/rating");
		assertThat(up.get("after").asInt()).isEqualTo(912);
		assertThat(up.get("arenaBefore").asInt()).isEqualTo(1);
		assertThat(up.get("arenaAfter").asInt()).isEqualTo(2);

		reach(player, 851, 2);
		match = start(player);
		assertThat(look(match, player).get("arena").asInt()).isEqualTo(2);
		db.sql("update casual_match set ends_at = now() - interval '1 second' where outcome is null").update();
		JsonNode down = look(match, player).at("/result/rating");
		assertThat(down.get("after").asInt()).isLessThanOrEqualTo(850);
		assertThat(down.get("arenaBefore").asInt()).isEqualTo(2);
		assertThat(down.get("arenaAfter").asInt()).isEqualTo(1);
		assertThat(arena(player)).isEqualTo(1);
	}

	@Test
	void anAccountFromBeforeArenasGoesWhereItsRatingBelongs() throws Exception {
		assertThat(arena(player)).as("no match yet").isEqualTo(1);
		reach(player, 860, null);
		assertThat(arena(player)).as("it was in Arena 1, so the line is 900").isEqualTo(1);
		reach(player, 960, null);
		assertThat(arena(player)).isEqualTo(2);
		assertThat(matches.rating(player)).isEqualTo(960);
	}

	@Test
	void aMatchThatWasOpenBeforeArenasGoesOnAsItWas() throws Exception {
		reach(player, 1100, null);
		db.sql("""
				insert into casual_match (id, guest_id, case_id, seed, build_at, ends_at, tests_left, opponent, opponent_design, opponent_score,
				    opponent_cost, bot_tries, mode, rating, opponent_rating)
				values (?, ?, 'ranked-3', 5, now() - interval '10 seconds', now() + interval '170 seconds', 2, 'Mira', ?::jsonb, 0, 100, 5, 'RANKED',
				    1100, 1100)""")
			.params(UUID.randomUUID(), player, json.writeValueAsString(level(1).startingDesign()))
			.update();
		String match = start(player);
		JsonNode open = look(match, player);
		assertThat(open.get("phase").asString()).isEqualTo("BUILD");
		assertThat(open.get("arena").asInt()).isEqualTo(1);
		assertThat(open.get("picking").isNull()).isTrue();
		assertThat(open.get("msLeft").asLong()).isBetween(150_000L, 170_000L);
		Level level = cases.find(Mode.RANKED, "ranked-3").orElseThrow();
		JsonNode result = ok(send(match + "/submit", level.referenceDesigns().getFirst().design(), player)).get("result");
		assertThat(result.get("outcome").asString()).isEqualTo("WIN");
		assertThat(result.at("/rating/after").asInt()).isGreaterThan(1100);
		assertThat(arena(player)).isEqualTo(3);
	}

	@Test
	void arenaTwoIsAHalfBuiltSystemWithoutPicking() throws Exception {
		reach(player, 900, 1);
		String match = start(player);
		JsonNode reading = look(match, player);
		assertThat(reading.get("picking").isNull()).isTrue();
		assertThat(reading.at("/problem/startingDesign/nodes").size()).isEqualTo(level(2).startingDesign().nodes().size());
		refused(send(match + "/pick", Map.of("picks", List.of("cache")), player), 409, "no_picking");
		pass(match, 31);
		assertThat(look(match, player).get("msLeft").asLong()).isBetween(290_000L, 300_000L);
		assertThat(ok(send(match + "/submit", level(2).referenceDesigns().getFirst().design(), player)).at("/result/you/score/total").asInt())
			.isGreaterThanOrEqualTo(85);
	}

	@Test
	void arenaThreeReadsThenPicksThenBuilds() throws Exception {
		reach(player, 1050, 2);
		JsonNode lobby = look("", player);
		assertThat(lobby.get("picks").asInt()).isEqualTo(4);
		assertThat(lobby.get("pickSeconds").asInt()).isEqualTo(30);
		String match = start(player);
		JsonNode reading = look(match, player);
		assertThat(reading.get("phase").asString()).isEqualTo("READ");
		assertThat(reading.get("msLeft").asLong()).isBetween(20_000L, 30_000L);
		assertThat(strings(reading.at("/picking/from"))).hasSize(10).doesNotContain("app-server", "database");
		refused(send(match + "/pick", Map.of("picks", List.of("cache")), player), 409, "reading");

		pass(match, 31);
		JsonNode picking = look(match, player);
		assertThat(picking.get("phase").asString()).isEqualTo("PICK");
		assertThat(picking.get("msLeft").asLong()).isBetween(20_000L, 30_000L);
		assertThat(picking.at("/opponent/status").asString()).isEqualTo("PICKING");
		refused(send(match + "/test", level(3).referenceDesigns().getFirst().design(), player), 409, "picking");
		refused(send(match + "/submit", level(3).referenceDesigns().getFirst().design(), player), 409, "picking");

		pick(match, GATEWAY);
		pass(match, 30);
		JsonNode building = look(match, player);
		assertThat(building.get("phase").asString()).isEqualTo("BUILD");
		assertThat(building.get("msLeft").asLong()).isBetween(405_000L, 420_000L);
		assertThat(strings(building.at("/picking/picks"))).isEqualTo(GATEWAY);
		assertThat(building.at("/problem/offered").valueStream().map(part -> part.get("type").asString())).containsExactlyInAnyOrder("app-server",
				"database", "api-gateway", "nosql-database", "cache", "cdn");
		refused(send(match + "/pick", Map.of("picks", List.of("queue")), player), 409, "picks_final");
	}

	@Test
	void aReloadKeepsThePicksAndTheTimer() throws Exception {
		String match = startPicking();
		pick(match, List.of("queue"));
		pick(match, List.of("api-gateway", "cdn"));
		pass(match, 12);
		for (int i = 0; i < 3; i++) {
			JsonNode again = look(match, player);
			assertThat(strings(again.at("/picking/picks"))).containsExactly("api-gateway", "cdn");
			assertThat(again.get("msLeft").asLong()).as("it goes on, and does not start again").isBetween(10_000L, 17_000L);
			assertThat(start(player)).isEqualTo(match);
		}
		pass(match, 40);
		List<String> final1 = strings(look(match, player).at("/picking/picks"));
		assertThat(final1).startsWith("api-gateway", "cdn").hasSize(4).doesNotHaveDuplicates();
		assertThat(strings(look(match, player).at("/picking/picks"))).isEqualTo(final1);
	}

	@Test
	void whoeverPicksNothingGetsFourAnyway() throws Exception {
		String match = startPicking();
		pass(match, 31);
		assertThat(strings(look(match, player).at("/picking/picks"))).hasSize(4).doesNotHaveDuplicates().isSubsetOf(level(3).offered());
	}

	@Test
	void badPicksAreRefusedAndChangeNothing() throws Exception {
		String match = startPicking();
		pick(match, List.of("cache"));
		refused(send(match + "/pick", Map.of("picks", List.of("cache", "cdn", "queue", "worker", "api-gateway")), player), 422, "bad_picks");
		refused(send(match + "/pick", Map.of("picks", List.of("cache", "cache")), player), 422, "bad_picks");
		refused(send(match + "/pick", Map.of("picks", List.of("app-server")), player), 422, "bad_picks");
		refused(send(match + "/pick", Map.of("picks", List.of("sharding")), player), 422, "bad_picks");
		refused(send(match + "/pick", Map.of(), player), 422, "bad_picks");
		refused(send(match + "/pick", Map.of("picks", java.util.Collections.singletonList(null)), player), 422, "bad_picks");
		refused(send(match + "/pick", Map.of("picks", List.of("cdn")), account("other")), 404, "no_match");
		assertThat(strings(look(match, player).at("/picking/picks"))).containsExactly("cache");
	}

	@Test
	void onlyPickedPartsWithinTheBudgetCanBeBuilt() throws Exception {
		String match = startPicking();
		pick(match, GATEWAY);
		pass(match, 31);
		Design withLimiter = level(3).referenceDesigns().get(1).design();
		assertThat(withLimiter.nodes()).extracting(Node::type).contains("rate-limiter");
		refused(send(match + "/test", withLimiter, player), 422, "not_available");
		refused(send(match + "/submit", withLimiter, player), 422, "not_available");

		Design good = level(3).referenceDesigns().getFirst().design();
		List<Node> nodes = new java.util.ArrayList<>(good.nodes());
		List<Link> links = new java.util.ArrayList<>(good.links());
		for (int i = 10; i < 16; i++) {
			nodes.add(new Node("nosql-database-" + i, "nosql-database"));
			links.add(new Link("app-server-1", "nosql-database-" + i));
		}
		refused(send(match + "/submit", new Design(nodes, links), player), 422, "over_budget");
		assertThat(look(match, player).get("testsLeft").asInt()).as("a refused design costs no test").isEqualTo(2);

		ok(send(match + "/test", good, player));
		JsonNode result = ok(send(match + "/submit", good, player)).get("result");
		assertThat(result.at("/you/score/total").asInt()).isGreaterThanOrEqualTo(85);
	}

	@Test
	void theOpponentsPicksStaySecretUntilTheEnd() throws Exception {
		String match = startPicking();
		pick(match, GATEWAY);
		String shown = look(match, player).toString();
		pass(match, 31);
		shown += look(match, player).toString();
		assertThat(shown).doesNotContainIgnoringCase("opponentDesign").doesNotContain("opponentPicks", "seed", "hidden", "failures", "savedFrom");
		assertThat(look(match, player).get("opponent").propertyNames()).containsExactlyInAnyOrder("name", "status", "rating", "msToReturn");
	}

	@Test
	void aBotInArenaThreeUsesNoMoreThanItMayPickAndStaysInTheBudget() throws Exception {
		for (int i = 0; i < 6; i++) {
			UUID guest = account("against" + i);
			reach(guest, 1100, 3);
			String match = start(guest);
			var row = db.sql("select opponent_design::text as design, opponent_cost as cost, bot_tries as tries, opponent_rating as rating from casual_match where id = ?::uuid")
				.param(match.substring(1))
				.query()
				.singleRow();
			assertThat(row.get("tries")).as("a bot").isNotNull();
			assertThat((Integer) row.get("rating")).isBetween(1075, 1125);
			assertThat((Integer) row.get("cost")).isLessThanOrEqualTo(level(3).budget());
			Set<String> types = new HashSet<>();
			json.readTree((String) row.get("design")).get("nodes").forEach(node -> types.add(node.get("type").asString()));
			types.removeAll(balance.ranked().free());
			assertThat(types).hasSizeLessThanOrEqualTo(4).isSubsetOf(level(3).offered());
		}
	}

	/** In Arena 4, with a design submitted and the attacks to choose. */
	private String attacking() throws Exception {
		reach(player, 1250, 4);
		String match = start(player);
		pass(match, 31);
		ok(send(match + "/pick", Map.of("picks", List.of("load-balancer", "cache", "object-storage", "circuit-breaker")), player));
		pass(match, 31);
		assertThat(look(match, player).get("msLeft").asLong()).isBetween(470_000L, 480_000L);
		assertThat(ok(send(match + "/submit", level(4).referenceDesigns().getFirst().design(), player)).get("phase").asString()).isEqualTo("ATTACK");
		return match;
	}

	@Test
	void aBotAttacksTooAndNothingOfItShowsBefore() throws Exception {
		assertThat(look("", player).get("attacks").asInt()).isZero();
		String match = attacking();
		assertThat(look("", player).get("attacks").asInt()).isEqualTo(2);
		JsonNode shown = look(match, player);
		Set<String> fields = new HashSet<>();
		shown.get("attack").propertyNames().forEach(fields::add);
		assertThat(fields).containsExactlyInAnyOrder("count", "points", "design", "options", "chosen", "ready");
		String theirs = db.sql("select opponent_attacks from casual_match where outcome is null").query(String.class).single();
		Attacks.Attack[] planned = json.readValue(theirs, Attacks.Attack[].class);
		Design own = level(4).referenceDesigns().getFirst().design();
		assertThat(planned).hasSize(2).doesNotHaveDuplicates().allMatch(attacks.on(own)::contains);
		long seed = db.sql("select seed from casual_match where outcome is null").query(Long.class).single();
		assertThat(List.of(planned)).as("worked out from what players know").isEqualTo(attacks.bot(own, level(4).known(), 2, seed, 4));

		assertThat(shown.at("/attack/points").asInt()).isEqualTo(20);
		Object options = json.treeToValue(shown.at("/attack/options"), Object.class);
		List<?> two = ((List<?>) options).subList(0, 2);
		JsonNode over = ok(send(match + "/attack", Map.of("attacks", two, "ready", true), player));
		if (over.get("phase").asString().equals("QUICK")) {
			db.sql("update casual_match set quick_at = now() - interval '1 hour' where outcome is null").update();
			over = look(match, player);
		}
		assertThat(over.at("/result/you/attacked/hits").size()).isEqualTo(2);
		assertThat(over.at("/result/you/attacked/hits/0/effect").asString()).isEqualTo(planned[0].effect().name());
		assertThat(over.at("/result/opponent/attacked/points").asDouble()).isBetween(0.0, 20.0);
		int expected = (int) Math.round(0.8 * (over.at("/result/you/score/goalPoints").asDouble() + over.at("/result/you/score/costPoints").asDouble()
				+ over.at("/result/you/score/failurePoints").asDouble()) + over.at("/result/you/attacked/points").asDouble());
		assertThat(over.at("/result/you/total").asInt()).isEqualTo(expected);
	}

	/** With nobody else around, the case, its bot, three tests, attacks and a result with real advice. */
	@Test
	void everyUpperArenaPlaysFromStartToEnd() throws Exception {
		for (int arena = 5; arena <= 7; arena++) {
			UUID guest = account("upper" + arena);
			reach(guest, balance.ranked().arena(arena).fromRating(), arena);
			String match = start(guest);
			Design design = level(arena).referenceDesigns().getFirst().design();
			assertThat(strings(look(match, guest).at("/picking/from"))).hasSize(10).isSubsetOf(level(arena).offered());
			pass(match, 31);
			List<String> picks = design.nodes().stream().map(Design.Node::type).distinct().filter(type -> !balance.ranked().free().contains(type)).toList();
			ok(send(match + "/pick", Map.of("picks", picks), guest));
			pass(match, 31);
			for (int test = 0; test < 3; test++) {
				assertThat(ok(send(match + "/test", design, guest)).toString()).doesNotContain("\"score\"", "hidden");
			}
			refused(send(match + "/test", design, guest), 409, "no_tests");
			assertThat(ok(send(match + "/submit", design, guest)).get("phase").asString()).isEqualTo("ATTACK");
			db.sql("update casual_match set attack_at = now() - interval '1 hour' where outcome is null").update();
			look(match, guest);
			db.sql("update casual_match set quick_at = now() - interval '1 hour' where outcome is null").update();
			JsonNode over = look(match, guest);
			assertThat(over.at("/result/you/score/total").asInt()).isGreaterThanOrEqualTo(85);
			assertThat(over.at("/result/you/attacked/hits").size()).as("drawn, because nobody chose").isEqualTo(2);
			assertThat(look(match + "/review", guest).get("marks").size()).isEqualTo(design.nodes().size());
			assertThat(over.at("/result/source/url").asString()).isEqualTo(level(arena).source().url());
			Set<String> types = new HashSet<>();
			over.at("/result/opponent/design/nodes").forEach(node -> types.add(node.get("type").asString()));
			types.removeAll(balance.ranked().free());
			assertThat(types).hasSizeLessThanOrEqualTo(4).isSubsetOf(level(arena).offered());
			assertThat(over.at("/result/opponent/overall/cost").asInt()).isLessThanOrEqualTo(level(arena).budget());
		}
	}

	@Test
	void aBotAttacksForASavedDesignAndACloseCallGoesToTheCheaperOne() throws Exception {
		UUID other = account("other");
		reach(other, 1250, 4);
		UUID first = player;
		player = other;
		String theirs = attacking();
		pass(theirs, 0);
		db.sql("update casual_match set attack_at = now() - interval '1 hour' where outcome is null").update();
		look(theirs, other);
		db.sql("update casual_match set quick_at = now() - interval '1 hour' where outcome is null").update();
		assertThat(look(theirs, other).get("phase").asString()).isEqualTo("OVER");
		int rating = matches.rating(other);

		player = first;
		String match = attacking();
		assertThat(db.sql("select kind from casual_match where outcome is null").query(String.class).single()).isEqualTo("SAVED");
		assertThat(db.sql("select opponent_attacks is not null from casual_match where outcome is null").query(Boolean.class).single()).isTrue();
		// The same attacks on the same design leave the same score, and saved designs answer no questions.
		db.sql("update casual_match set attacks = opponent_attacks, attack_at = now() - interval '1 hour' where outcome is null").update();
		JsonNode over = look(match, player);
		assertThat(over.at("/result/reason").asString()).isEqualTo("EVEN");
		assertThat(over.at("/result/you/total")).isEqualTo(over.at("/result/opponent/total"));
		assertThat(matches.rating(other)).as("whoever is saved keeps their rating").isEqualTo(rating);
		refused(send(match + "/attack", Map.of("attacks", List.of(), "ready", false), player), 409, "attacks_final");
	}

	@Test
	void noAttacksBeforeArenaFour() throws Exception {
		reach(player, 1100, 3);
		String match = start(player);
		pass(match, 61);
		refused(send(match + "/attack", Map.of("attacks", List.of(), "ready", false), player), 409, "no_attacks");
		assertThat(db.sql("select count(*) from casual_match where attack_at is not null").query(Integer.class).single()).isZero();
	}

	@Test
	void aSavedDesignComesBeforeABotInTheNewArenasToo() throws Exception {
		for (int arena = 2; arena <= 3; arena++) {
			int rating = arena == 2 ? 900 : 1050;
			UUID other = account("other" + arena);
			reach(other, rating, arena);
			String theirs = start(other);
			assertThat(db.sql("select bot_tries from casual_match where id = ?::uuid").param(theirs.substring(1)).query(Integer.class).optional())
				.as("nobody has played it, so it is a bot").isPresent();
			Design design = level(arena).referenceDesigns().getFirst().design();
			if (arena == 3) {
				pass(theirs, 31);
				ok(send(theirs + "/pick", Map.of("picks", GATEWAY), other));
			}
			pass(theirs, 31);
			ok(send(theirs + "/submit", design, other));

			UUID near = account("near" + arena);
			reach(near, rating + 60, arena);
			String match = start(near);
			assertThat(look(match, near).at("/opponent/name").asString()).isEqualTo("other" + arena);
			assertThat(look(match, near).at("/opponent/rating").asInt()).isEqualTo(rating);

			UUID far = account("far" + arena);
			reach(far, rating + 101, arena);
			assertThat(look(start(far), far).at("/opponent/name").asString()).as("too far away").isIn(balance.casual().names());

			db.sql("update casual_match set ends_at = now() - interval '1 second' where outcome is null").update();
			assertThat(look(match, near).at("/result/opponent/design")).isEqualTo(json.valueToTree(design));
			reach(near, rating + 60, arena);
			assertThat(look(start(near), near).at("/opponent/name").asString()).as("never the same one twice").isIn(balance.casual().names());
		}
	}
}
