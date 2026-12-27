package game.play;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.offset;
import static org.hamcrest.Matchers.containsString;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.stream.IntStream;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.RequestPostProcessor;

import game.engine.Components;
import game.problem.Sandbox;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/** Simulation mode, through its real endpoint. */
@SpringBootTest
@AutoConfigureMockMvc
class SimulationApiTest {

	private static final List<String> SHOP = List.of("users>load-balancer-1", "load-balancer-1>app-server-1",
			"load-balancer-1>app-server-2", "app-server-1>database-1", "app-server-2>database-1");

	private static final List<String> REPORTS = List.of("users>app-server-1", "app-server-1>queue-1", "queue-1>worker-1");

	private static final String BODY = """
			{"design":{"nodes":[{"id":"a","type":"app-server"},{"id":"db","type":"database"}],
			"links":[{"from":"users","to":"a"},{"from":"a","to":"db"}]},"traffic":{"READ":100},"events":[]}""";

	private static final RequestPostProcessor PLAYER = SignedIn.as(UUID.randomUUID());

	private static final Map<String, Object> PAGES = Map.of("READ", 400, "WRITE", 50);

	@Autowired
	private MockMvc web;

	@Autowired
	private JdbcClient db;

	@Autowired
	private JsonMapper json;

	@Autowired
	private Sandbox sandbox;

	@Autowired
	private Components components;

	@Test
	void playersMayBuildWithTheNineComponentsThatNeedNoLevel() throws Exception {
		web.perform(get("/api/simulate").with(PLAYER))
			.andExpect(status().isOk())
			.andExpect(jsonPath("$.offered.length()").value(9))
			.andExpect(jsonPath("$.traffic.READ.most").isNumber());
		assertThat(sandbox.offered()).containsExactlyInAnyOrder("cdn", "load-balancer", "app-server", "cache", "database",
				"read-replica", "object-storage", "queue", "worker");
		assertThat(sandbox.offered()).allMatch(type -> components.find(type) != null);
		assertThat(sandbox.limits()).containsOnlyKeys(sandbox.offered());
	}

	@Test
	void aGuestCannotSeeOrRunIt() throws Exception {
		web.perform(get("/api/simulate"))
			.andExpect(status().isUnauthorized())
			.andExpect(jsonPath("$.length()").value(1))
			.andExpect(jsonPath("$.issues[0].code").value("sign_in"));
		for (String body : List.of(BODY, BODY.replace("[]}", "[{\"action\":\"SPIKE\",\"second\":5}]}"))) {
			web.perform(post("/api/simulate").with(PLAYER).contentType(MediaType.APPLICATION_JSON).content(body))
				.andExpect(status().isOk());
			web.perform(post("/api/simulate").contentType(MediaType.APPLICATION_JSON).content(body))
				.andExpect(status().isUnauthorized())
				.andExpect(jsonPath("$.timeline").doesNotExist())
				.andExpect(jsonPath("$.issues[0].code").value("sign_in"));
		}
	}

	@Test
	void everyComponentWorksInOneDesign() throws Exception {
		JsonNode result = run(List.of("users>cdn-1", "cdn-1>load-balancer-1", "cdn-1>object-storage-1",
				"load-balancer-1>app-server-1", "app-server-1>cache-1", "app-server-1>database-1",
				"app-server-1>read-replica-1", "database-1>read-replica-1", "app-server-1>object-storage-1",
				"app-server-1>queue-1", "queue-1>worker-1"), Map.of("READ", 400, "WRITE", 50, "STATIC", 500, "TASK", 40));
		assertThat(result.get("timeline")).hasSize(sandbox.seconds());
		assertThat(result.get("overall").get("goalMet").asBoolean()).isTrue();
	}

	@Test
	void aRunLeavesNothingBehind() throws Exception {
		int guests = count("guest");
		int attempts = count("attempt");
		send(SHOP, PAGES).andExpect(status().isOk())
			.andExpect(header().doesNotExist("Set-Cookie"))
			.andExpect(jsonPath("$.length()").value(2))
			.andExpect(jsonPath("$.score").doesNotExist());
		assertThat(count("guest")).isEqualTo(guests);
		assertThat(count("attempt")).isEqualTo(attempts);
	}

	@Test
	void theSameRunGivesTheSameResult() throws Exception {
		assertThat(run(SHOP, PAGES, spike(20))).isEqualTo(run(SHOP, PAGES, spike(20)));
	}

	@Test
	void aKilledComponentStaysDownFromThatSecondOn() throws Exception {
		JsonNode before = run(SHOP, PAGES);
		JsonNode after = run(SHOP, PAGES, kill(20, "app-server-2"));
		assertSameUntil(20, before, after);
		for (int second = 20; second < sandbox.seconds(); second++) {
			assertThat(at(after, second, "app-server-2").get("state").asString()).isEqualTo("DOWN");
		}
		// The one that was picked, and not the other.
		assertThat(at(after, 20, "app-server-1").get("state").asString()).isNotEqualTo("DOWN");
		assertThat(second(before, 20).get("failed").asDouble()).isZero();
		assertThat(second(after, 20).get("failed").asDouble()).isGreaterThan(100);
		// The load balancer notices, and the other server takes everything.
		assertThat(at(after, 30, "app-server-2").get("received").asDouble()).isZero();
		assertThat(at(after, 30, "app-server-1").get("received").asDouble())
			.isGreaterThan(1.9 * at(before, 30, "app-server-1").get("received").asDouble());
	}

	@Test
	void aSpikeMultipliesTrafficAndPasses() throws Exception {
		JsonNode before = run(SHOP, PAGES);
		JsonNode after = run(SHOP, PAGES, spike(30));
		assertSameUntil(30, before, after);
		int end = 30 + sandbox.lastsSeconds();
		for (int second = 30; second < sandbox.seconds(); second++) {
			double times = second < end ? sandbox.spikeTimes() : 1;
			assertThat(second(after, second).get("newRequests").asDouble())
				.isCloseTo(times * second(before, second).get("newRequests").asDouble(), offset(0.001));
		}
		assertThat(at(after, 32, "database-1").get("state").asString()).isEqualTo("STRUGGLING");
	}

	@Test
	void aSlowDatabaseHoldsUpTheServers() throws Exception {
		JsonNode before = run(SHOP, PAGES);
		JsonNode after = run(SHOP, PAGES, slow(10, "database-1"));
		assertSameUntil(10, before, after);
		assertThat(at(after, 10, "database-1").get("capacity").asDouble())
			.isEqualTo(at(before, 10, "database-1").get("capacity").asDouble() / sandbox.slowBy());
		assertThat(at(after, 14, "app-server-1").get("capacity").asDouble())
			.isLessThan(at(before, 14, "app-server-1").get("capacity").asDouble() / 2);
		assertThat(second(after, 14).get("retries").asDouble()).isPositive();
		int end = 10 + sandbox.lastsSeconds();
		assertThat(at(after, end, "database-1").get("capacity").asDouble())
			.isEqualTo(at(before, end, "database-1").get("capacity").asDouble());
	}

	@Test
	void aSecondEventKeepsWhatTheFirstOneDid() throws Exception {
		JsonNode none = run(SHOP, PAGES);
		JsonNode one = run(SHOP, PAGES, slow(10, "database-1"));
		JsonNode two = run(SHOP, PAGES, slow(10, "database-1"), kill(18, "app-server-1"));
		assertSameUntil(10, none, two);
		assertSameUntil(18, one, two);
		assertThat(second(two, 18)).isNotEqualTo(second(one, 18));
		assertThat(at(two, 18, "app-server-1").get("state").asString()).isEqualTo("DOWN");
		assertThat(at(two, 18, "database-1").get("capacity").asDouble())
			.isEqualTo(at(one, 18, "database-1").get("capacity").asDouble());
		assertThat(run(SHOP, PAGES, kill(18, "app-server-1"), slow(10, "database-1"))).isEqualTo(two);
	}

	@Test
	void eventsWorkInTheFirstAndTheLastSecond() throws Exception {
		int last = sandbox.seconds() - 1;
		assertThat(at(run(SHOP, PAGES, kill(0, "database-1")), 0, "database-1").get("state").asString()).isEqualTo("DOWN");
		assertSameUntil(last, run(SHOP, PAGES), run(SHOP, PAGES, kill(last, "database-1")));
	}

	@Test
	void aQueueFillsUpWhenTheWorkerFallsBehind() throws Exception {
		JsonNode result = run(REPORTS, Map.of("TASK", 100));
		double waiting = 0;
		for (int second = 0; second < 30; second++) {
			double now = at(result, second, "queue-1").get("waiting").asDouble();
			assertThat(now).isGreaterThan(waiting);
			waiting = now;
		}
		assertThat(at(result, 59, "queue-1").get("errors").asDouble()).isPositive();
		assertThat(at(run(REPORTS, Map.of("TASK", 30)), 59, "queue-1").get("waiting").asDouble()).isZero();
	}

	@Test
	void trafficOutsideTheCapsIsRejected() throws Exception {
		rejected(send(SHOP, Map.of("READ", 5001)), "bad_traffic", "Set reads from 0 to 5,000 a second.");
		rejected(send(SHOP, Map.of("READ", -1)), "bad_traffic", "Set reads from 0");
		rejected(send(SHOP, Map.of("READ", 1e300)), "bad_traffic", "Set reads from 0");
		rejected(send(SHOP, Map.of("READ", 0)), "no_traffic", "Set some traffic first.");
		rejected(send(SHOP, Map.of()), "no_traffic", "Set some traffic first.");
		send(SHOP, Map.of("VIDEO", 5)).andExpect(status().isBadRequest());
		body("{\"design\":{\"nodes\":[],\"links\":[]},\"traffic\":{\"READ\":null},\"events\":[]}")
			.andExpect(status().isUnprocessableContent());
	}

	@Test
	void theGraphRulesStillHold() throws Exception {
		rejected(send(List.of("users>database-1"), PAGES), "illegal_link", "cannot connect");
		rejected(send(List.of("users>app-server-1", "app-server-1>cache-1"), PAGES), "no_route", "nowhere to send");
		rejected(send(REPORTS.subList(0, 2), Map.of("TASK", 10)), "not_connected", "queue-1");
		List<String> many = new ArrayList<>(List.of("users>load-balancer-1"));
		IntStream.rangeClosed(1, 5).forEach(i -> {
			many.add("load-balancer-1>app-server-" + i);
			many.add("app-server-" + i + ">database-1");
		});
		rejected(send(many, PAGES), "too_many", "At most 4 app-server");
		List<String> huge = IntStream.range(0, 5000).mapToObj(i -> "users>app-server-" + i).toList();
		rejected(send(huge, PAGES), "too_big", "too big");
	}

	@Test
	void eventsThatMakeNoSenseAreRejected() throws Exception {
		rejected(send(SHOP, PAGES, kill(60, "database-1")), "bad_event", "Pick a second from 1 to 60.");
		rejected(send(SHOP, PAGES, spike(-1)), "bad_event", "Pick a second from 1 to 60.");
		rejected(send(SHOP, PAGES, kill(5, "cache-1")), "bad_event", "on the board");
		rejected(send(SHOP, PAGES, kill(5, null)), "bad_event", "on the board");
		rejected(send(SHOP, PAGES, kill(5, "users")), "bad_event", "on the board");
		rejected(send(SHOP, PAGES, slow(5, "app-server-1")), "bad_event", "Only a database can be slowed");
		rejected(send(SHOP, PAGES, event("SPIKE", 5, "database-1")), "bad_event", "whole system");
		rejected(send(SHOP, PAGES, kill(5, "database-1"), kill(9, "database-1")), "bad_event", "already down at second 10");
		rejected(send(SHOP, PAGES, slow(9, "database-1"), kill(5, "database-1")), "bad_event", "already down at second 10");
		rejected(send(SHOP, PAGES, slow(5, "database-1"), slow(9, "database-1")), "bad_event", "already slow at second 10");
		rejected(send(SHOP, PAGES, spike(5), spike(9)), "bad_event", "already spiking at second 10");
		send(SHOP, PAGES, spike(5), spike(5 + sandbox.lastsSeconds())).andExpect(status().isOk());
		send(SHOP, PAGES, event("EXPLODE", 5, "database-1")).andExpect(status().isBadRequest());
		body("{\"score\":100}").andExpect(status().isBadRequest());
		body("{}").andExpect(status().isUnprocessableContent());
	}

	private void assertSameUntil(int until, JsonNode before, JsonNode after) {
		for (int second = 0; second < until; second++) {
			assertThat(second(after, second)).as("second " + second).isEqualTo(second(before, second));
		}
		assertThat(second(after, until)).as("second " + until).isNotEqualTo(second(before, until));
	}

	private static void rejected(ResultActions answer, String code, String message) throws Exception {
		answer.andExpect(status().isUnprocessableContent())
			.andExpect(jsonPath("$.issues[0].code").value(code))
			.andExpect(jsonPath("$.issues[0].message").value(containsString(message)));
	}

	private JsonNode run(List<String> links, Map<String, Object> traffic, Object... events) throws Exception {
		return json.readTree(send(links, traffic, events).andExpect(status().isOk()).andReturn().getResponse().getContentAsString());
	}

	/** Links are written "from>to", and a node's type is its id without the number. */
	private ResultActions send(List<String> links, Map<String, Object> traffic, Object... events) throws Exception {
		List<Map<String, String>> pairs = links.stream()
			.map(link -> link.split(">"))
			.map(ends -> Map.of("from", ends[0], "to", ends[1]))
			.toList();
		List<Map<String, String>> nodes = pairs.stream()
			.map(link -> link.get("to"))
			.distinct()
			.map(id -> Map.of("id", id, "type", id.replaceAll("-\\d+$", "")))
			.toList();
		return body(json.writeValueAsString(
				Map.of("design", Map.of("nodes", nodes, "links", pairs), "traffic", traffic, "events", List.of(events))));
	}

	private ResultActions body(String body) throws Exception {
		return web.perform(post("/api/simulate").with(PLAYER).contentType(MediaType.APPLICATION_JSON).content(body));
	}

	private static Map<String, Object> kill(int second, String node) {
		return event("KILL", second, node);
	}

	private static Map<String, Object> slow(int second, String node) {
		return event("SLOW", second, node);
	}

	private static Map<String, Object> spike(int second) {
		return event("SPIKE", second, null);
	}

	private static Map<String, Object> event(String action, int second, String node) {
		return node == null ? Map.of("action", action, "second", second)
				: Map.of("action", action, "second", second, "node", node);
	}

	private static JsonNode second(JsonNode result, int second) {
		return result.get("timeline").get(second);
	}

	private static JsonNode at(JsonNode result, int second, String id) {
		for (JsonNode component : second(result, second).get("components")) {
			if (component.get("id").asString().equals(id)) {
				return component;
			}
		}
		throw new AssertionError("no " + id);
	}

	private int count(String table) {
		return db.sql("select count(*) from " + table).query(Integer.class).single();
	}
}
