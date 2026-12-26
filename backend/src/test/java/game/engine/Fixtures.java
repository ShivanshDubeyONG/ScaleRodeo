package game.engine;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import game.engine.Design.Link;
import game.engine.Design.Node;
import game.engine.Problem.Failure;
import game.engine.Problem.Flow;
import game.engine.Problem.Kind;

/** Small round numbers, separate from the real balance files, so expected values can be worked out by hand. */
final class Fixtures {

	static final Balance BALANCE = new Balance(60, 20, 20, 0.5, List.of(50, 70, 85), 0.7, 0.95, 0.95, 2000, 0.5, 0.95);

	static final Component BALANCER = new Component("load-balancer", 30, 10_000, 1, 0, 3, List.of("app-server"));

	static final Component SERVER = new Component("app-server", 40, 100, 10, 20, 0, List.of("database"));

	static final Component DATABASE = new Component("database", 90, 1000, 5, 0, 0, List.of());

	static final Components COMPONENTS = new Components(List.of("load-balancer", "app-server"),
			List.of(BALANCER, SERVER, DATABASE));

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
		return new Problem(30, List.of(new Flow(Kind.READ, perSecond, 0, 30)), 0, List.of(failures), 300, 0.99, 300, 200,
				List.of("load-balancer", "app-server", "database"), Map.of());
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
