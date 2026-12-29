package game.search;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeSet;

import game.engine.Component;
import game.engine.Components;
import game.engine.Design;
import game.engine.Design.Link;
import game.engine.Design.Node;
import game.engine.DesignCheck;
import game.engine.Problem;
import game.engine.Role;
import game.search.Change.Kind;

/** Every single change to a design that leaves something the player could have submitted. */
final class Moves {

	private static final Comparator<Link> LINK_ORDER = Comparator.comparing(Link::from).thenComparing(Link::to);

	private final Components components;

	private final Problem problem;

	Moves(Components components, Problem problem) {
		this.components = components;
		this.problem = problem;
	}

	List<Change> from(Design design) {
		List<Change> all = new ArrayList<>();
		design.nodes().forEach(node -> all.add(remove(design, node)));
		problem.offered().forEach(type -> add(design, type, all));
		design.nodes().forEach(node -> swap(design, node, all));
		reconnect(design, all);

		Map<String, Change> legal = new LinkedHashMap<>();
		for (Change change : all) {
			if (isLegal(change)) {
				legal.putIfAbsent(change.signature(), change);
			}
		}
		return List.copyOf(legal.values());
	}

	/**
	 * Parts that may not stand alone yet, together with the first one behind them, such as a queue and its worker. It takes
	 * two additions, but neither of them can come first.
	 */
	List<Change> pairs(Design design) {
		List<Change> all = new ArrayList<>();
		for (String type : problem.offered()) {
			List<String> behind = components.find(type).connectsTo();
			if (design.nodes().stream().anyMatch(node -> behind.contains(node.type()))) {
				continue;
			}
			for (String second : behind.stream().filter(problem.offered()::contains).toList()) {
				Node node = new Node(freeId(design, second), second);
				List<Node> nodes = new ArrayList<>(design.nodes());
				nodes.add(node);
				List<Change> added = new ArrayList<>();
				add(new Design(nodes, design.links()), type, added);
				for (Change first : added) {
					List<Link> connected = new ArrayList<>(first.connected());
					connected.add(new Link(first.node(), node.id()));
					all.add(change(Kind.ADD, first.node(), first.design().nodes(), design.links(), connected, first.disconnected()));
				}
			}
		}
		return all.stream().filter(this::isLegal).toList();
	}

	boolean isLegal(Change change) {
		return DesignCheck.all(change.design(), problem, components).isEmpty();
	}

	/** Takes a component out and connects what was in front of it to what was behind it, where that is allowed. */
	Change remove(Design design, Node node) {
		List<String> before = design.links().stream().filter(l -> l.to().equals(node.id())).map(Link::from).toList();
		List<String> after = design.links().stream().filter(l -> l.from().equals(node.id())).map(Link::to).toList();
		List<Link> gone = design.links().stream().filter(l -> l.to().equals(node.id()) || l.from().equals(node.id())).toList();
		List<Link> left = new ArrayList<>(design.links());
		left.removeAll(gone);

		List<Link> added = new ArrayList<>();
		for (String from : before) {
			for (String to : after) {
				connect(design, from, to, left, added);
			}
		}
		// What still gets nothing may be used by another neighbour instead: files by the server, once the CDN is gone.
		for (String to : after) {
			for (String from : after) {
				if (left.stream().noneMatch(l -> l.to().equals(to)) && added.stream().noneMatch(l -> l.to().equals(to))) {
					connect(design, from, to, left, added);
				}
			}
		}
		List<Node> nodes = design.nodes().stream().filter(other -> !other.equals(node)).toList();
		return change(Kind.REMOVE, node.id(), nodes, design.links(), added, gone);
	}

	private void connect(Design design, String from, String to, List<Link> left, List<Link> added) {
		Link link = new Link(from, to);
		if (mayConnect(type(design, from), type(design, to)) && !left.contains(link)) {
			added.add(link);
		}
	}

	private void add(Design design, String type, List<Change> all) {
		Node node = new Node(freeId(design, type), type);
		List<Node> nodes = new ArrayList<>(design.nodes());
		nodes.add(node);

		// Beside one of the same type, with the same connections.
		for (Node twin : design.nodes()) {
			if (twin.type().equals(type)) {
				List<Link> added = new ArrayList<>();
				for (Link link : design.links()) {
					if (link.to().equals(twin.id())) {
						added.add(new Link(link.from(), node.id()));
					}
					else if (link.from().equals(twin.id())) {
						added.add(new Link(node.id(), link.to()));
					}
				}
				all.add(change(Kind.ADD, node.id(), nodes, design.links(), added, List.of()));
			}
		}

		// Between two types that are connected now, such as a load balancer in front of the servers.
		Map<String, List<Link>> byTypes = new LinkedHashMap<>();
		for (Link link : design.links()) {
			String from = type(design, link.from());
			String to = type(design, link.to());
			if (mayConnect(from, type) && mayConnect(type, to)) {
				byTypes.computeIfAbsent(from + ">" + to, key -> new ArrayList<>()).add(link);
			}
		}
		for (List<Link> replaced : byTypes.values()) {
			TreeSet<Link> added = new TreeSet<>(LINK_ORDER);
			for (Link link : replaced) {
				added.add(new Link(link.from(), node.id()));
				added.add(new Link(node.id(), link.to()));
			}
			all.add(change(Kind.ADD, node.id(), nodes, design.links(), added, replaced));
		}

		// Behind everything that could use it, for every choice of which types get to.
		List<String> askers = design.nodes().stream().map(Node::type).distinct().filter(from -> mayConnect(from, type)).toList();
		for (int choice = 1; choice < 1 << askers.size(); choice++) {
			List<Link> added = new ArrayList<>();
			for (Node from : design.nodes()) {
				int asker = askers.indexOf(from.type());
				if (asker >= 0 && (choice >> asker & 1) == 1) {
					added.add(new Link(from.id(), node.id()));
				}
			}
			all.add(change(Kind.ADD, node.id(), nodes, design.links(), added, List.of()));
		}

		// Behind one database of several, for a copy of only that shard.
		for (Node database : design.nodes()) {
			if (role(type) == Role.STANDBY && mayConnect(database.type(), type)
					&& design.links().stream().noneMatch(link -> link.from().equals(database.id()) && role(type(design, link.to())) == Role.STANDBY)) {
				all.add(change(Kind.ADD, node.id(), nodes, design.links(), List.of(new Link(database.id(), node.id())), List.of()));
			}
			if (role(type) == Role.REPLICA && role(database.type()) == Role.DATABASE) {
				List<Link> added = new ArrayList<>(List.of(new Link(database.id(), node.id())));
				design.nodes()
					.stream()
					.filter(sharder -> role(sharder.type()) == Role.SHARDER && design.links().contains(new Link(sharder.id(), database.id())))
					.forEach(sharder -> added.add(new Link(sharder.id(), node.id())));
				if (added.size() > 1) {
					all.add(change(Kind.ADD, node.id(), nodes, design.links(), added, List.of()));
				}
			}
		}
	}

	private Role role(String type) {
		return components.find(type).role();
	}

	/** Puts another component that does the same job in this one's place, such as a queue with more room. */
	private void swap(Design design, Node old, List<Change> all) {
		for (String type : problem.offered()) {
			if (type.equals(old.type()) || components.find(type).role() != components.find(old.type()).role()) {
				continue;
			}
			Node node = new Node(freeId(design, type), type);
			List<Node> nodes = design.nodes().stream().map(each -> each.equals(old) ? node : each).toList();
			List<Link> links = design.links()
				.stream()
				.map(link -> new Link(link.from().equals(old.id()) ? node.id() : link.from(),
						link.to().equals(old.id()) ? node.id() : link.to()))
				.toList();
			all.add(new Change(Kind.SWAP, node.id(), old.id(), List.of(), List.of(), new Design(nodes, links)));
		}
	}

	private void reconnect(Design design, List<Change> all) {
		List<Link> missing = new ArrayList<>();
		List<String> sources = new ArrayList<>(design.nodes().stream().map(Node::id).toList());
		sources.add(Design.USERS);
		for (String from : sources) {
			for (Node to : design.nodes()) {
				Link link = new Link(from, to.id());
				if (mayConnect(type(design, from), to.type()) && !design.links().contains(link)) {
					missing.add(link);
				}
			}
		}
		for (Link link : missing) {
			all.add(change(Kind.CONNECT, null, design.nodes(), design.links(), List.of(link), List.of()));
		}
		for (Link old : design.links()) {
			all.add(change(Kind.DISCONNECT, null, design.nodes(), design.links(), List.of(), List.of(old)));
			for (Link link : missing) {
				if (link.from().equals(old.from()) || link.to().equals(old.to())) {
					all.add(change(Kind.MOVE, null, design.nodes(), design.links(), List.of(link), List.of(old)));
				}
			}
		}
	}

	/** Lists are sorted, so the order something was built in cannot settle a tie. */
	private static Change change(Kind kind, String node, List<Node> nodes, List<Link> links, Iterable<Link> added,
			List<Link> removed) {
		TreeSet<Link> connected = new TreeSet<>(LINK_ORDER);
		added.forEach(connected::add);
		List<Link> next = new ArrayList<>(links);
		next.removeAll(removed);
		next.addAll(connected);
		return new Change(kind, node, null, List.copyOf(connected), removed.stream().sorted(LINK_ORDER).toList(),
				new Design(List.copyOf(nodes), next));
	}

	private boolean mayConnect(String from, String to) {
		if (from.equals(Design.USERS)) {
			return components.entryPoints().contains(to);
		}
		Component component = components.find(from);
		return component.connectsTo().contains(to);
	}

	private static String type(Design design, String id) {
		return design.nodes().stream().filter(node -> node.id().equals(id)).findFirst().map(Node::type).orElse(Design.USERS);
	}

	/** The lowest number that is not taken, like the board does it. */
	private static String freeId(Design design, String type) {
		int number = 1;
		while (true) {
			String id = type + "-" + number++;
			if (design.nodes().stream().noneMatch(node -> node.id().equals(id))) {
				return id;
			}
		}
	}
}
