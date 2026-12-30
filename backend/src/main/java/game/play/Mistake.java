package game.play;

import game.engine.Design;
import game.engine.Design.Node;
import game.search.Review.Bottleneck;
import game.search.Review.Reason;

/**
 * What cost a submitted design the most, short enough to keep with the match and the same for every board.
 *
 * @param bottleneck a {@link Reason}, or {@link #NONE}
 * @param type of the component to blame, null if none was
 */
record Mistake(String bottleneck, String type) {

	/** Nothing was lost. */
	static final String NONE = "NONE";

	/** @param worst null if nothing was lost */
	static Mistake of(Bottleneck worst, Design design) {
		if (worst == null) {
			return new Mistake(NONE, null);
		}
		// All of them are of one type.
		String type = design.nodes().stream().filter(node -> worst.components().contains(node.id())).map(Node::type).findFirst().orElse(null);
		return new Mistake(worst.reason().name(), type);
	}

	boolean isNone() {
		return bottleneck.equals(NONE);
	}
}
