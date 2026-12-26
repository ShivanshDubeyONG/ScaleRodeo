package game.search;

import java.util.List;

import game.engine.Design;
import game.engine.Design.Link;

/**
 * One change to a design, and the design it leads to.
 *
 * @param node the component that was added or removed, null if only a connection changed
 */
public record Change(Kind kind, String node, List<Link> connected, List<Link> disconnected, Design design) {

	/** Simplest first, which settles ties. */
	public enum Kind {
		REMOVE, ADD, DISCONNECT, CONNECT, MOVE
	}

	/** The same for the same change, however the list of changes was made. */
	String signature() {
		return kind + " " + node + " " + connected + " " + disconnected;
	}
}
