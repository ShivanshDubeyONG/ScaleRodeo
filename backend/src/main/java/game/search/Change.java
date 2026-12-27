package game.search;

import java.util.List;

import game.engine.Design;
import game.engine.Design.Link;

/**
 * One change to a design, and the design it leads to.
 *
 * @param node the component that was added or removed, null if only a connection changed
 * @param other for ADD, a second component that came along because the first is no use without it. For SWAP, the one that
 * was replaced and whose connections the new one took over. Null in every other case
 */
public record Change(Kind kind, String node, String other, List<Link> connected, List<Link> disconnected, Design design) {

	/** Simplest first, which settles ties. */
	public enum Kind {
		REMOVE, ADD, SWAP, DISCONNECT, CONNECT, MOVE
	}

	/** The same for the same change, however the list of changes was made. */
	String signature() {
		return kind + " " + node + " " + other + " " + connected + " " + disconnected;
	}
}
