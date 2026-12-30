package game.engine;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.TreeSet;
import java.util.stream.Collectors;

import game.engine.Design.Link;
import game.engine.Design.Node;
import game.engine.InvalidDesignException.Issue;
import game.engine.Problem.Kind;

/** Decides whether a design may run. Says nothing about whether it is any good. */
public final class DesignCheck {

	private DesignCheck() {
	}

	/** A design whose ids and types are known to be fine, looked up once. A bot has hundreds of ideas checked for each one it tries. */
	private record Graph(Design design, Map<String, Component> parts, Map<String, List<String>> next, Map<String, List<String>> before) {

		static Graph of(Design design, Components components) {
			Map<String, Component> parts = new HashMap<>();
			Map<String, List<String>> next = new HashMap<>();
			Map<String, List<String>> before = new HashMap<>();
			design.nodes().forEach(node -> parts.put(node.id(), components.find(node.type())));
			for (Link link : design.links()) {
				next.computeIfAbsent(link.from(), from -> new ArrayList<>()).add(link.to());
				before.computeIfAbsent(link.to(), to -> new ArrayList<>()).add(link.from());
			}
			return new Graph(design, parts, next, before);
		}

		Role role(String id) {
			return parts.get(id).role();
		}

		List<String> next(String id) {
			return next.getOrDefault(id, List.of());
		}

		List<String> next(String id, Role role) {
			List<String> found = new ArrayList<>();
			for (String to : next(id)) {
				if (role(to) == role) {
					found.add(to);
				}
			}
			return found;
		}

		List<String> before(String id) {
			return before.getOrDefault(id, List.of());
		}

		List<String> with(Role role) {
			return design.nodes().stream().map(Node::id).filter(id -> role(id) == role).toList();
		}
	}

	/** Refuses a design that breaks any rule of this problem. */
	public static void require(Design design, Problem problem, Components components) {
		List<Issue> issues = all(design, problem, components);
		if (!issues.isEmpty()) {
			throw new InvalidDesignException(issues);
		}
	}

	/** Everything a player's design must satisfy: the graph, the components on offer, the level's limits and the budget. */
	public static List<Issue> all(Design design, Problem problem, Components components) {
		List<Issue> issues = new ArrayList<>(graph(design, components));
		if (!issues.isEmpty()) {
			return issues;
		}
		Graph graph = Graph.of(design, components);
		checkRoutes(graph, problem, components, issues);
		checkShards(graph, problem, issues);
		problem.extras().needs().forEach((type, needed) -> {
			if (design.nodes().stream().anyMatch(node -> node.type().equals(type)) && design.nodes().stream().noneMatch(node -> node.type().equals(needed))) {
				issues.add(new Issue("needs", type + " cannot start without " + needed + ". Keep one on the board."));
			}
		});
		int cost = 0;
		for (Node node : design.nodes()) {
			cost += graph.parts().get(node.id()).cost();
			if (!problem.offered().contains(node.type())) {
				issues.add(new Issue("not_available", node.type() + " is not available here."));
			}
		}
		problem.limits().forEach((type, most) -> {
			if (design.nodes().stream().filter(node -> node.type().equals(type)).count() > most) {
				issues.add(new Issue("too_many", "At most " + most + " " + type + " allowed here. Remove one."));
			}
		});
		if (cost > problem.budget()) {
			issues.add(new Issue("over_budget", "This design costs $" + cost + ". The budget is $" + problem.budget() + "."));
		}
		return issues;
	}

	/** Whether the graph makes sense: known components, allowed connections, one entry, everything connected, no loops. */
	public static List<Issue> graph(Design design, Components components) {
		if (design == null || design.nodes() == null || design.links() == null
				|| design.nodes().stream().anyMatch(Objects::isNull) || design.links().stream().anyMatch(Objects::isNull)) {
			return List.of(new Issue("malformed", "A design needs a list of nodes and a list of links."));
		}
		if (design.nodes().isEmpty()) {
			return List.of(new Issue("empty", "Place at least one component first."));
		}

		List<Issue> issues = new ArrayList<>();
		Set<String> ids = new HashSet<>();
		for (Node node : design.nodes()) {
			if (node.id() == null || node.id().isBlank() || node.id().equals(Design.USERS) || !ids.add(node.id())) {
				issues.add(new Issue("bad_id", "Every component needs its own id."));
			}
			if (node.type() == null || components.find(node.type()) == null) {
				issues.add(new Issue("unknown_component", "There is no component called " + node.type() + "."));
			}
		}
		if (!issues.isEmpty()) {
			return issues;
		}

		Graph graph = Graph.of(design, components);
		checkLinks(graph, components, issues);
		if (issues.isEmpty() && hasLoop(graph)) {
			issues.add(new Issue("loop", "Connections cannot form a loop."));
		}
		if (issues.isEmpty()) {
			checkConnected(graph, issues);
		}
		return issues;
	}

	private static void checkLinks(Graph graph, Components components, List<Issue> issues) {
		Set<Link> seen = new HashSet<>();
		int entries = 0;
		for (Link link : graph.design().links()) {
			boolean fromUsers = Design.USERS.equals(link.from());
			if ((!fromUsers && !graph.parts().containsKey(link.from())) || !graph.parts().containsKey(link.to())) {
				issues.add(new Issue("unknown_node", "A connection points at a component that is not on the board."));
				continue;
			}
			if (!seen.add(link)) {
				issues.add(new Issue("duplicate_link", link.from() + " is already connected to " + link.to() + "."));
				continue;
			}
			String to = graph.parts().get(link.to()).type();
			String from = fromUsers ? Design.USERS : graph.parts().get(link.from()).type();
			List<String> allowed = fromUsers ? components.entryPoints() : graph.parts().get(link.from()).connectsTo();
			if (!allowed.contains(to)) {
				issues.add(new Issue("illegal_link", from + " cannot connect to " + to + "."));
			}
			if (fromUsers) {
				entries++;
			}
		}
		if (issues.isEmpty() && entries != 1) {
			issues.add(new Issue("one_entry", "Users must connect to exactly one component."));
		}
	}

	private static void checkConnected(Graph graph, List<Issue> issues) {
		for (Node node : graph.design().nodes()) {
			List<String> before = graph.before(node.id());
			if (before.isEmpty()) {
				issues.add(new Issue("not_connected", "Nothing sends traffic to " + node.id() + ". Connect it or remove it."));
			}
			Role role = graph.role(node.id());
			if (role.copiesDatabase() && before.stream().noneMatch(from -> !from.equals(Design.USERS) && graph.role(from) == Role.DATABASE)) {
				issues.add(new Issue("nothing_to_copy", node.id() + " has nothing to copy. Connect a database to it."));
			}
			if (role == Role.STANDBY && before.size() > 1) {
				issues.add(new Issue("too_many", node.id() + " can only stand in for one other. Remove a connection to it."));
			}
			if (role.needsNext() && graph.next(node.id()).isEmpty()) {
				issues.add(new Issue("not_connected", node.id() + " has nowhere to send its requests. Connect it to something."));
			}
		}
	}

	/** Follows each kind of traffic through the design, to find components that would be asked for something they cannot do. */
	private static void checkRoutes(Graph graph, Problem problem, Components components, List<Issue> issues) {
		for (Kind kind : Kind.values()) {
			if (problem.flows().stream().noneMatch(flow -> flow.kind() == kind)) {
				continue;
			}
			List<String> reached = new ArrayList<>(graph.next(Design.USERS));
			for (int i = 0; i < reached.size(); i++) {
				String id = reached.get(i);
				Role role = graph.role(id);
				List<String> takers = takers(graph, id, role, kind);
				for (String taker : takers) {
					if (!reached.contains(taker)) {
						reached.add(taker);
					}
				}
				if (takers.isEmpty() && !role.answers(kind)) {
					Set<String> could = components.components()
						.stream()
						.filter(c -> role.asks(kind).contains(c.role()) && problem.offered().contains(c.type()))
						.map(Component::type)
						.collect(Collectors.toCollection(TreeSet::new));
					issues.add(new Issue("no_route", id + " has nowhere to send " + kind.plural() + ". Connect it to "
							+ String.join(" or ", could) + "."));
				}
			}
		}
	}

	private static List<String> takers(Graph graph, String id, Role role, Kind kind) {
		if (role.sharesOut()) {
			return graph.next(id).stream().filter(to -> !graph.role(to).isHelper()).toList();
		}
		for (Role asked : role.asks(kind)) {
			List<String> found = graph.next(id, asked);
			if (!found.isEmpty()) {
				return found;
			}
		}
		return List.of();
	}

	/** Where several databases share the records, one component decides which has which, and everyone asks through it. */
	private static void checkShards(Graph graph, Problem problem, List<Issue> issues) {
		List<String> sharders = graph.with(Role.SHARDER);
		List<String> databases = graph.with(Role.DATABASE);
		if (sharders.size() > 1) {
			issues.add(new Issue("too_many", "Only one component can decide where records live. Remove " + sharders.getLast() + "."));
		}
		if (!sharders.isEmpty()) {
			for (Link link : graph.design().links()) {
				if (!link.from().equals(Design.USERS) && List.of(Role.SERVER, Role.BREAKER).contains(graph.role(link.from()))
						&& List.of(Role.DATABASE, Role.REPLICA).contains(graph.role(link.to()))) {
					issues.add(new Issue("skips_sharding", link.from() + " cannot know which records " + link.to()
							+ " has. Connect it to " + sharders.getFirst() + " instead."));
				}
			}
		}
		if (problem.move() != null) {
			problem.move().from().stream().filter(id -> !databases.contains(id))
				.forEach(id -> issues.add(new Issue("records_gone", id + " has records in it. Keep it on the board.")));
		}
	}

	/** Repeatedly removes nodes that nothing left points at. Whatever cannot be removed is in a loop. */
	private static boolean hasLoop(Graph graph) {
		Set<String> left = new HashSet<>(graph.parts().keySet());
		boolean removed = true;
		while (removed) {
			Set<String> pointedAt = new HashSet<>();
			left.forEach(id -> pointedAt.addAll(graph.next(id)));
			removed = left.retainAll(pointedAt);
		}
		return !left.isEmpty();
	}
}
