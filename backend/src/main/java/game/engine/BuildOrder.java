package game.engine;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.TreeSet;
import java.util.stream.IntStream;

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
		List<Node> nodes = design.nodes();
		List<String> ids = nodes.stream().map(Node::id).toList();
		boolean[] first = new boolean[nodes.size()];
		for (int i = 0; i < first.length; i++) {
			first[i] = components.find(nodes.get(i).type()).role().comesFirst();
		}
		// Users are at -1.
		int[] from = design.links().stream().mapToInt(link -> ids.indexOf(link.from())).toArray();
		int[] to = design.links().stream().mapToInt(link -> ids.indexOf(link.to())).toArray();

		int[] rank = ranks(nodes, from, to);
		int[] depth = depths(first, from, to);
		return IntStream.range(0, nodes.size())
			.boxed()
			.sorted(Comparator.comparing((Integer i) -> depth[i]).thenComparing(i -> rank[i]).thenComparing(ids::get))
			.map(nodes::get)
			.toList();
	}

	/** Each pass tells nodes apart by their neighbours one step further away, until that makes no difference any more. */
	private static int[] ranks(List<Node> nodes, int[] from, int[] to) {
		int[] rank = new int[nodes.size()];
		for (int pass = 0; pass <= rank.length; pass++) {
			String[] look = new String[rank.length];
			for (int i = 0; i < rank.length; i++) {
				look[i] = nodes.get(i).type() + rank[i] + " in" + neighbours(i, to, from, rank) + " out" + neighbours(i, from, to, rank);
			}
			List<String> distinct = new ArrayList<>(new TreeSet<>(List.of(look)));
			boolean changed = false;
			for (int i = 0; i < rank.length; i++) {
				int now = distinct.indexOf(look[i]);
				changed |= now != rank[i];
				rank[i] = now;
			}
			if (!changed) {
				break;
			}
		}
		return rank;
	}

	/** Ranks of what is at the other end of this node's connections, lowest first. */
	private static List<Integer> neighbours(int node, int[] here, int[] there, int[] rank) {
		List<Integer> found = new ArrayList<>();
		for (int i = 0; i < here.length; i++) {
			if (here[i] == node) {
				found.add(there[i] < 0 ? -1 : rank[there[i]]);
			}
		}
		found.sort(null);
		return found;
	}

	private static int[] depths(boolean[] first, int[] from, int[] to) {
		int[] depth = new int[first.length];
		boolean changed = true;
		while (changed) {
			changed = false;
			for (int link = 0; link < from.length; link++) {
				if (from[link] < 0) {
					continue;
				}
				int above = depth[from[link]];
				for (int other = 0; other < from.length && !first[to[link]]; other++) {
					if (from[other] == from[link] && first[to[other]]) {
						above = Math.max(above, depth[to[other]]);
					}
				}
				if (depth[to[link]] <= above) {
					depth[to[link]] = above + 1;
					changed = true;
				}
			}
		}
		return depth;
	}
}
