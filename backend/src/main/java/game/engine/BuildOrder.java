package game.engine;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.TreeSet;

import game.engine.Design.Link;
import game.engine.Design.Node;

/**
 * Puts a design's nodes in one fixed order, upstream first, that depends on its shape and not on the order it was built
 * in or the ids it was given. A cache or ID generator comes before the other components its server asks, because what they
 * get depends on it.
 */
final class BuildOrder {

	private BuildOrder() {
	}

	static List<Node> of(Design design, Components components) {
		Map<String, Integer> rank = new TreeMap<>();
		Map<String, Integer> depth = new TreeMap<>();
		design.nodes().forEach(node -> {
			rank.put(node.id(), 0);
			depth.put(node.id(), 0);
		});

		// Each pass tells nodes apart by their neighbours one step further away.
		for (int pass = 0; pass <= design.nodes().size(); pass++) {
			Map<String, String> look = new TreeMap<>();
			for (Node node : design.nodes()) {
				look.put(node.id(), node.type() + rank.get(node.id()) + " in" + ranks(design, rank, node, true) + " out"
						+ ranks(design, rank, node, false));
			}
			List<String> distinct = new ArrayList<>(new TreeSet<>(look.values()));
			look.forEach((id, value) -> rank.put(id, distinct.indexOf(value)));

			for (Link link : design.links()) {
				if (!link.from().equals(Design.USERS)) {
					int above = depth.get(link.from());
					if (!components.role(design, link.to()).comesFirst()) {
						for (Link other : design.links()) {
							if (other.from().equals(link.from()) && components.role(design, other.to()).comesFirst()) {
								above = Math.max(above, depth.get(other.to()));
							}
						}
					}
					depth.merge(link.to(), above + 1, Math::max);
				}
			}
		}

		return design.nodes()
			.stream()
			.sorted(Comparator.comparing((Node node) -> depth.get(node.id()))
				.thenComparing(node -> rank.get(node.id()))
				.thenComparing(Node::id))
			.toList();
	}

	private static List<Integer> ranks(Design design, Map<String, Integer> rank, Node node, boolean incoming) {
		return design.links()
			.stream()
			.filter(link -> (incoming ? link.to() : link.from()).equals(node.id()))
			.map(link -> rank.getOrDefault(incoming ? link.from() : link.to(), -1))
			.sorted()
			.toList();
	}
}
