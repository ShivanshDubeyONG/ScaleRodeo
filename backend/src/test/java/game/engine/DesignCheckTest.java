package game.engine;

import static game.engine.Fixtures.*;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.Test;

import game.engine.Design.Link;
import game.engine.Design.Node;
import game.engine.InvalidDesignException.Issue;
import game.engine.Problem.Flow;
import game.engine.Problem.Kind;

class DesignCheckTest {

	private static final Node APP = new Node("app", "app-server");

	private static final Node DB = new Node("db", "database");

	private static final Link ENTRY = new Link("users", "app");

	private static final Link APP_TO_DB = new Link("app", "db");

	private static List<String> codes(List<Node> nodes, List<Link> links) {
		return DesignCheck.graph(new Design(nodes, links), COMPONENTS).stream().map(Issue::code).toList();
	}

	@Test
	void legalDesignsPass() {
		assertThat(DesignCheck.all(oneServer(), steady(1), COMPONENTS)).isEmpty();
		assertThat(DesignCheck.all(balanced(3), steady(1), COMPONENTS)).isEmpty();
	}

	@Test
	void unfinishedBoardsAreRejectedWhenRun() {
		assertThat(codes(List.of(), List.of())).containsExactly("empty");
		assertThat(codes(List.of(APP, DB), List.of(APP_TO_DB))).containsExactly("one_entry");
		assertThat(codes(List.of(APP, DB), List.of(ENTRY))).containsExactly("not_connected", "not_connected");
		assertThatThrownBy(() -> ENGINE.run(new Design(List.of(), List.of()), steady(1), 1))
			.isInstanceOf(InvalidDesignException.class);
	}

	@Test
	void badGraphsAreRejected() {
		assertThat(codes(List.of(APP, DB), List.of(new Link("users", "db"), APP_TO_DB))).containsExactly("illegal_link");
		assertThat(codes(List.of(APP, DB), List.of(ENTRY, APP_TO_DB, new Link("db", "app")))).containsExactly("illegal_link");
		assertThat(codes(List.of(APP, DB), List.of(ENTRY, APP_TO_DB, APP_TO_DB))).containsExactly("duplicate_link");
		assertThat(codes(List.of(APP, DB), List.of(ENTRY, new Link("app", "ghost")))).containsExactly("unknown_node");
		assertThat(codes(List.of(APP, APP, DB), List.of(ENTRY, APP_TO_DB))).containsExactly("bad_id");
		assertThat(codes(List.of(APP, new Node("x", "blockchain")), List.of(ENTRY))).containsExactly("unknown_component");
		assertThat(DesignCheck.graph(new Design(null, null), COMPONENTS)).extracting(Issue::code).containsExactly("malformed");
	}

	@Test
	void loopsAreRejected() {
		// The real connection rules cannot form a loop yet, so this uses a server that may call other servers.
		Component chatty = new Component("app-server", Role.SERVER, 40, 100, 10, 20, 0, 0, 0, Map.of(), 0, false, false, false,
				List.of("app-server", "database"));
		Components components = new Components(List.of("app-server"), List.of(chatty, DATABASE));
		Design loop = new Design(List.of(APP, new Node("app2", "app-server"), DB),
				List.of(ENTRY, APP_TO_DB, new Link("app", "app2"), new Link("app2", "app")));

		assertThat(DesignCheck.graph(loop, components)).extracting(Issue::code).containsExactly("loop");
		assertThatThrownBy(() -> new Engine(components, BALANCE).run(loop, steady(1), 1))
			.isInstanceOf(InvalidDesignException.class);
	}

	@Test
	void onlyAProblemCanLimitHowManyOfAComponentThereAre() {
		Design twoDatabases = new Design(List.of(APP, DB, new Node("db2", "database")),
				List.of(ENTRY, APP_TO_DB, new Link("app", "db2")));
		Problem p = steady(1);
		assertThat(DesignCheck.all(twoDatabases, p, COMPONENTS)).isEmpty();

		Problem limited = new Problem(p.seconds(), p.flows(), 0, p.popular(), 1, 1, 0, 0, 0, 0, p.failures(), 300, 0.99, 300, 200, p.offered(),
				Map.of("database", 1), null, false);
		assertThat(DesignCheck.all(twoDatabases, limited, COMPONENTS)).extracting(Issue::code).containsExactly("too_many");
		assertThat(DesignCheck.all(balanced(3), limited, COMPONENTS)).isEmpty();
	}

	@Test
	void everyKindOfTrafficNeedsSomewhereToGo() {
		Problem mixed = problem(Map.of(), 1, List.of(), new Flow(Kind.READ, 1, 0, 30), new Flow(Kind.WRITE, 1, 0, 30));
		// A cache does not store anything for good, and a replica cannot take writes.
		assertThat(issues(mixed, "users>app-server", "app-server>cache")).containsExactly(
				"app-server has nowhere to send reads. Connect it to database or read-replica.",
				"app-server has nowhere to send writes. Connect it to database.");
		assertThat(issues(mixed, "users>cdn", "cdn>object-storage")).hasSize(2)
			.allMatch(message -> message.endsWith("Connect it to app-server or load-balancer."));
		assertThat(issues(mixed, "users>app-server", "app-server>database", "app-server>cache")).isEmpty();
	}

	@Test
	void aReplicaNeedsADatabaseToCopyAndAQueueNeedsAWorker() {
		assertThat(issues(steady(1), "users>app-server", "app-server>database", "app-server>read-replica"))
			.containsExactly("read-replica has nothing to copy. Connect a database to it.");
		assertThat(issues(steady(1), "users>app-server", "app-server>database", "app-server>queue"))
			.containsExactly("queue has nowhere to send its requests. Connect it to something.");
	}

	private static List<String> issues(Problem problem, String... links) {
		return DesignCheck.all(design(links), problem, COMPONENTS).stream().map(Issue::message).toList();
	}

	@Test
	void budgetAndAvailabilityAreChecked() {
		// 30 + 90 + 5 * 40 = 320, over the budget of 300.
		assertThat(DesignCheck.all(balanced(5), steady(1), COMPONENTS)).extracting(Issue::code).containsExactly("over_budget");

		Problem p = steady(1);
		Problem noBalancer = new Problem(p.seconds(), p.flows(), 0, p.popular(), 1, 1, 0, 0, 0, 0, p.failures(), 300, 0.99, 300, 200,
				List.of("app-server", "database"), Map.of(), null, false);
		assertThat(DesignCheck.all(balanced(2), noBalancer, COMPONENTS)).extracting(Issue::code)
			.containsExactly("not_available");
	}
}
