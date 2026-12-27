package game.engine;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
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
		checkRoutes(design, problem, components, issues);
		checkShards(design, problem, components, issues);
		int cost = 0;
		for (Node node : design.nodes()) {
			cost += components.find(node.type()).cost();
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

		checkLinks(design, components, ids, issues);
		if (issues.isEmpty() && hasLoop(design)) {
			issues.add(new Issue("loop", "Connections cannot form a loop."));
		}
		if (issues.isEmpty()) {
			checkConnected(design, components, issues);
		}
		return issues;
	}

	private static void checkLinks(Design design, Components components, Set<String> ids, List<Issue> issues) {
		Set<Link> seen = new HashSet<>();
		int entries = 0;
		for (Link link : design.links()) {
			boolean fromUsers = Design.USERS.equals(link.from());
			if ((!fromUsers && !ids.contains(link.from())) || !ids.contains(link.to())) {
				issues.add(new Issue("unknown_node", "A connection points at a component that is not on the board."));
				continue;
			}
			if (!seen.add(link)) {
				issues.add(new Issue("duplicate_link", link.from() + " is already connected to " + link.to() + "."));
				continue;
			}
			String to = type(design, link.to());
			String from = fromUsers ? Design.USERS : type(design, link.from());
			List<String> allowed = fromUsers ? components.entryPoints() : components.find(from).connectsTo();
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

	private static void checkConnected(Design design, Components components, List<Issue> issues) {
		for (Node node : design.nodes()) {
			if (design.links().stream().noneMatch(link -> link.to().equals(node.id()))) {
				issues.add(new Issue("not_connected", "Nothing sends traffic to " + node.id() + ". Connect it or remove it."));
			}
			Role role = components.find(node.type()).role();
			if (role == Role.REPLICA && design.links().stream().noneMatch(link -> link.to().equals(node.id())
					&& !link.from().equals(Design.USERS) && components.role(design, link.from()) == Role.DATABASE)) {
				issues.add(new Issue("nothing_to_copy", node.id() + " has nothing to copy. Connect a database to it."));
			}
			if (role.needsNext() && design.links().stream().noneMatch(link -> link.from().equals(node.id()))) {
				issues.add(new Issue("not_connected", node.id() + " has nowhere to send its requests. Connect it to something."));
			}
		}
	}

	/** Follows each kind of traffic through the design, to find components that would be asked for something they cannot do. */
	private static void checkRoutes(Design design, Problem problem, Components components, List<Issue> issues) {
		for (Kind kind : Kind.values()) {
			if (problem.flows().stream().noneMatch(flow -> flow.kind() == kind)) {
				continue;
			}
			List<String> reached = new ArrayList<>(next(design, Design.USERS));
			for (int i = 0; i < reached.size(); i++) {
				String id = reached.get(i);
				Role role = components.role(design, id);
				List<String> takers = role.sharesOut() ? next(design, id) : role.asks(kind)
					.stream()
					.map(asked -> next(design, id).stream().filter(to -> components.role(design, to) == asked).toList())
					.filter(found -> !found.isEmpty())
					.findFirst()
					.orElse(List.of());
				takers.stream().filter(taker -> !reached.contains(taker)).forEach(reached::add);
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

	/** Where several databases share the records, one component decides which has which, and everyone asks through it. */
	private static void checkShards(Design design, Problem problem, Components components, List<Issue> issues) {
		List<String> sharders = with(design, components, Role.SHARDER);
		List<String> databases = with(design, components, Role.DATABASE);
		if (sharders.size() > 1) {
			issues.add(new Issue("too_many", "Only one component can decide where records live. Remove " + sharders.getLast() + "."));
		}
		if (!sharders.isEmpty()) {
			for (Link link : design.links()) {
				if (!link.from().equals(Design.USERS) && components.role(design, link.from()) == Role.SERVER
						&& List.of(Role.DATABASE, Role.REPLICA).contains(components.role(design, link.to()))) {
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

	private static List<String> with(Design design, Components components, Role role) {
		return design.nodes().stream().map(Node::id).filter(id -> components.role(design, id) == role).toList();
	}

	private static List<String> next(Design design, String id) {
		return design.links().stream().filter(link -> link.from().equals(id)).map(Link::to).toList();
	}

	/** Repeatedly removes nodes that nothing left points at. Whatever cannot be removed is in a loop. */
	private static boolean hasLoop(Design design) {
		Set<String> left = new HashSet<>();
		design.nodes().forEach(node -> left.add(node.id()));
		boolean removed = true;
		while (removed) {
			removed = left.removeIf(id -> design.links().stream()
				.noneMatch(link -> link.to().equals(id) && left.contains(link.from())));
		}
		return !left.isEmpty();
	}

	private static String type(Design design, String id) {
		return design.nodes().stream().filter(node -> node.id().equals(id)).findFirst().orElseThrow().type();
	}
}
