package game.engine;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import game.engine.Design.Link;
import game.engine.Design.Node;
import game.engine.Problem.Failure;
import game.engine.Problem.Flow;
import game.engine.Problem.Kind;
import game.engine.Problem.Popular;

/** Small round numbers, separate from the real balance files, so expected values can be worked out by hand. */
final class Fixtures {

	static final Balance BALANCE = new Balance(60, 20, 20, 0.5, List.of(50, 70, 85), 0.7, 0.95, 0.95, 2000, 0.5, 0.95,
			new Balance.Review(10, 5, 0.9, 100), null, null, null, null, null, null,
			new Balance.Breaker(0.5, 0.1, 2), null, null, null, null, null);

	static final Component BALANCER = new Component("load-balancer", Role.BALANCER, 30, 10_000, 1, 0, 3, 0, 0, Map.of(), 0, false, false, false,
			List.of("app-server", "waiting-room", "fair-queue"));

	static final Component SERVER = new Component("app-server", Role.SERVER, 40, 100, 10, 20, 0, 0, 0,
			Map.of(Kind.STATIC, 2.0, Kind.TASK, 10.0), 0, false, false, false,
			List.of("cache", "lease-cache", "id-generator", "sharding", "data-service", "early-switch", "checked-switch", "database", "read-replica",
					"object-storage", "queue", "event-stream"));

	static final Component DATABASE = new Component("database", Role.DATABASE, 90, 1000, 5, 0, 0, 0, 0, Map.of(), 0, false, false, false,
			List.of("read-replica"));

	static final Component CACHE = new Component("cache", Role.CACHE, 50, 1000, 1, 0, 0, 1000, 0, Map.of(), 0, false, false, false, List.of());

	static final Component CDN = new Component("cdn", Role.CDN, 60, 1000, 2, 0, 0, 1000, 0, Map.of(), 0, false, false, false,
			List.of("load-balancer", "app-server", "object-storage"));

	static final Component STORAGE = new Component("object-storage", Role.FILES, 20, 500, 50, 0, 0, 0, 0, Map.of(), 0, false, false, false,
			List.of());

	static final Component REPLICA = new Component("read-replica", Role.REPLICA, 70, 1000, 5, 0, 0, 0, 20, Map.of(), 0, false, false, false,
			List.of());

	static final Component QUEUE = new Component("queue", Role.QUEUE, 30, 1000, 2, 0, 0, 100, 0, Map.of(), 0, false, false, false,
			List.of("worker"));

	static final Component WORKER = new Component("worker", Role.WORKER, 40, 5, 200, 0, 0, 0, 0, Map.of(), 0, false, false, false, List.of());

	/** Far more room than the queue. */
	static final Component STREAM = new Component("event-stream", Role.QUEUE, 70, 1000, 5, 0, 0, 1000, 0, Map.of(), 0, false, false, false,
			List.of("worker"));

	/** 10 a second from each caller. */
	static final Component LIMITER = new Component("rate-limiter", Role.LIMITER, 15, 10_000, 1, 0, 0, 0, 0, Map.of(), 10, false, false, false,
			List.of("load-balancer", "app-server", "waiting-room", "fair-queue"));

	/** 20 writes a second, picked at random. */
	static final Component ROOM = new Component("waiting-room", Role.ROOM, 15, 10_000, 1, 0, 0, 1000, 0, Map.of(), 20, false, false, false,
			List.of("app-server"));

	/** The same, oldest first. */
	static final Component FAIR = new Component("fair-queue", Role.ROOM, 25, 10_000, 1, 0, 0, 1000, 0, Map.of(), 20, true, false, false,
			List.of("app-server"));

	/** One request fetches what is missing. */
	static final Component LEASE = new Component("lease-cache", Role.CACHE, 60, 1000, 1, 0, 0, 1000, 0, Map.of(), 0, false, true,
			false, List.of());

	/** Room for 100 a second. */
	static final Component GENERATOR = new Component("id-generator", Role.ISSUER, 30, 100, 1, 0, 0, 0, 0, Map.of(), 0, false, false,
			false, List.of());

	static final Component SHARDING = sharder("sharding", false, false);

	static final Component DATA_SERVICE = sharder("data-service", true, false);

	static final Component EARLY = sharder("early-switch", false, false);

	static final Component CHECKED = sharder("checked-switch", false, true);

	private static Component sharder(String type, boolean combines, boolean waitsForCopy) {
		return new Component(type, Role.SHARDER, 20, 10_000, 1, 0, 0, 0, 0, Map.of(), 0, false, combines, waitsForCopy,
				List.of("database", "read-replica"));
	}

	static final Components COMPONENTS = new Components(
			List.of("cdn", "load-balancer", "app-server", "rate-limiter", "waiting-room", "fair-queue"),
			List.of(CDN, BALANCER, SERVER, CACHE, DATABASE, REPLICA, STORAGE, QUEUE, WORKER, STREAM, LIMITER, ROOM, FAIR, LEASE, SHARDING,
					DATA_SERVICE, EARLY, CHECKED, GENERATOR));

	static final Engine ENGINE = new Engine(COMPONENTS, BALANCE);

	static Design oneServer() {
		return new Design(List.of(new Node("app", "app-server"), new Node("db", "database")),
				List.of(new Link("users", "app"), new Link("app", "db")));
	}

	static Design balanced(int servers) {
		List<Node> nodes = new ArrayList<>(List.of(new Node("lb", "load-balancer"), new Node("db", "database")));
		List<Link> links = new ArrayList<>(List.of(new Link("users", "lb")));
		for (int i = 1; i <= servers; i++) {
			nodes.add(new Node("app" + i, "app-server"));
			links.add(new Link("lb", "app" + i));
			links.add(new Link("app" + i, "db"));
		}
		return new Design(nodes, links);
	}

	/** 30 seconds of steady reads with no random variation. */
	static Problem steady(double perSecond, Failure... failures) {
		return problem(Map.of(), 1, List.of(failures), new Flow(Kind.READ, perSecond, 0, 30));
	}

	/** 30 seconds with no random variation. Files travel 400 ms, and answers may be 2 seconds out of date. */
	static Problem problem(Map<Kind, Popular> popular, double queriesPerRead, List<Failure> failures, Flow... flows) {
		return new Problem(30, List.of(flows), 0, popular, queriesPerRead, 1, 400, 2, 0, 0, failures, 300, 0.99, 300, 200,
				List.of("cdn", "load-balancer", "app-server", "cache", "database", "read-replica", "object-storage", "queue",
						"worker"),
				Map.of(), null, false);
	}

	/** 30 seconds with no random variation, 25 queries for a write, and a limit on waiting. */
	static Problem waiting(int maxWaitSeconds, int fairWithinSeconds, Flow... flows) {
		return new Problem(30, List.of(flows), 0, Map.of(), 1, 25, 0, 0, maxWaitSeconds, fairWithinSeconds, List.of(), 300, 0.95,
				400, 200, COMPONENTS.components().stream().map(Component::type).toList(), Map.of(), null, false);
	}

	/** Links are written "from>to", and a node's type is its id without the number. */
	static Design design(String... links) {
		List<Node> nodes = new ArrayList<>();
		List<Link> all = new ArrayList<>();
		for (String link : links) {
			String[] ends = link.split(">");
			all.add(new Link(ends[0], ends[1]));
			for (String id : ends) {
				Node node = new Node(id, id.replaceAll("-?\\d+$", ""));
				if (!id.equals(Design.USERS) && !nodes.contains(node)) {
					nodes.add(node);
				}
			}
		}
		return new Design(nodes, all);
	}

	static Result.ComponentSecond at(Result result, int second, String id) {
		return result.timeline()
			.get(second)
			.components()
			.stream()
			.filter(component -> component.id().equals(id))
			.findFirst()
			.orElseThrow();
	}

	private Fixtures() {
	}
}
