package game.engine;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Objects;
import java.util.Set;

import game.engine.Design.Link;
import game.engine.Design.Node;
import game.engine.InvalidDesignException.Issue;

/** Decides whether a design may run. Says nothing about whether it is any good. */
public final class DesignCheck {

	private DesignCheck() {
	}

	/** Everything a player's design must satisfy: the graph, the components on offer and the budget. */
	public static List<Issue> all(Design design, Problem problem, Components components) {
		List<Issue> issues = new ArrayList<>(graph(design, components));
		if (!issues.isEmpty()) {
			return issues;
		}
		int cost = 0;
		for (Node node : design.nodes()) {
			cost += components.find(node.type()).cost();
			if (!problem.offered().contains(node.type())) {
				issues.add(new Issue("not_available", node.type() + " is not available in this level."));
			}
		}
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

		for (Component component : components.components()) {
			long count = design.nodes().stream().filter(node -> node.type().equals(component.type())).count();
			if (component.maxPerDesign() > 0 && count > component.maxPerDesign()) {
				issues.add(new Issue("too_many",
						"A design can have at most " + component.maxPerDesign() + " " + component.type() + "."));
			}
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
				issues.add(new Issue("not_connected", "Nothing sends traffic to " + node.id() + "."));
			}
			boolean needsNext = !components.find(node.type()).connectsTo().isEmpty();
			if (needsNext && design.links().stream().noneMatch(link -> link.from().equals(node.id()))) {
				issues.add(new Issue("not_connected", node.id() + " has nowhere to send its requests."));
			}
		}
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
