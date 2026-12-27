package game.search;

import java.util.List;

import game.engine.Design;
import game.engine.Design.Link;

/**
 * One change to a design, and the design it leads to: one component or one connection, with the wiring that comes with it.
 *
 * @param node the component that was added or removed, null if only a connection changed
 * @param replaced for SWAP, the component whose connections the new one took over, otherwise null
 */
public record Change(Kind kind, String node, String replaced, List<Link> connected, List<Link> disconnected, Design design) {

	/** Simplest first, which settles ties. */
	public enum Kind {
		REMOVE, ADD, SWAP, DISCONNECT, CONNECT, MOVE
	}

	/** The same for the same change, however the list of changes was made. */
	String signature() {
		return kind + " " + node + " " + replaced + " " + connected + " " + disconnected;
	}
}
