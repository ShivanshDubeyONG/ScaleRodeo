package game.engine;

import java.util.List;

import game.engine.Problem.Kind;

/** What a component does with traffic. Several components can share a role and differ only in their numbers. */
public enum Role {

	BALANCER, SERVER, DATABASE, CACHE, CDN, FILES, REPLICA, QUEUE, WORKER, LIMITER, ROOM, SHARDER, ISSUER;

	/** Whether it can finish this kind of request without asking anything else. */
	boolean answers(Kind kind) {
		return switch (this) {
			// A server with no object storage keeps files on its own disk, and with no queue does slow tasks itself.
			case SERVER, FILES -> kind == Kind.STATIC || (this == SERVER && kind == Kind.TASK);
			case DATABASE -> kind == Kind.READ || kind == Kind.WRITE;
			case CACHE, REPLICA -> kind == Kind.READ;
			case QUEUE, WORKER -> kind == Kind.TASK;
			case BALANCER, CDN, LIMITER, ROOM, SHARDER, ISSUER -> false;
		};
	}

	/** Who it asks for this kind of request, best first. Caches and ID generators are left out: they come before any of these. */
	List<Role> asks(Kind kind) {
		return switch (this) {
			case BALANCER -> List.of(ROOM, SERVER);
			case LIMITER -> List.of(BALANCER, ROOM, SERVER);
			case ROOM -> List.of(SERVER);
			case SERVER -> switch (kind) {
				case READ -> List.of(SHARDER, REPLICA, DATABASE);
				case WRITE -> List.of(SHARDER, DATABASE);
				case STATIC -> List.of(FILES);
				case TASK -> List.of(QUEUE);
			};
			case SHARDER -> kind == Kind.READ || kind == Kind.WRITE ? List.of(DATABASE) : List.of();
			case CDN -> kind == Kind.STATIC ? List.of(FILES, BALANCER, SERVER) : List.of(BALANCER, SERVER);
			default -> List.of();
		};
	}

	/** Whether a server asks it first, and asks others with what it gets. */
	boolean comesFirst() {
		return this == CACHE || this == ISSUER;
	}

	/** Whether it sends something to everyone behind it. The others ask the first in {@link #asks} that is there. */
	boolean sharesOut() {
		return this == BALANCER || this == LIMITER;
	}

	/** Whether it is no use without another component behind it. */
	boolean needsNext() {
		return this == BALANCER || this == SERVER || this == CDN || this == QUEUE || this == LIMITER || this == ROOM
				|| this == SHARDER;
	}
}
