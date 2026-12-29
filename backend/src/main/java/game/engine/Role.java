package game.engine;

import java.util.List;

import game.engine.Problem.Kind;

/** What a component does with traffic. Several components can share a role and differ only in their numbers. */
public enum Role {

	BALANCER, SERVER, DATABASE, CACHE, CDN, FILES, REPLICA, QUEUE, WORKER, LIMITER, ROOM, SHARDER, ISSUER, BREAKER, CHECKER, SEARCH_INDEX, GEO_INDEX, FEED, SCALER, ROUTER,
	REGION, STANDBY, PACER, KEYS, SHEDDER, KEEPER;

	/** Whether it can finish this kind of request without asking anything else. */
	boolean answers(Kind kind) {
		return switch (this) {
			// A server with no object storage keeps files on its own disk, and with no queue does slow tasks itself.
			case SERVER, FILES -> kind == Kind.STATIC || (this == SERVER && kind == Kind.TASK);
			case DATABASE -> kind.looksUp() || kind == Kind.WRITE;
			case REPLICA -> kind.looksUp();
			case CACHE, FEED -> kind == Kind.READ;
			case SEARCH_INDEX -> kind == Kind.SEARCH;
			case GEO_INDEX -> kind == Kind.NEARBY;
			case REGION -> true;
			case QUEUE, WORKER -> kind == Kind.TASK;
			case BALANCER, CDN, LIMITER, ROOM, SHARDER, ISSUER, BREAKER, CHECKER, SCALER, ROUTER, STANDBY, PACER, KEYS, SHEDDER, KEEPER -> false;
		};
	}

	/** Who it asks for this kind of request, best first. Caches, ID generators and key stores are left out: they come before any of these. */
	List<Role> asks(Kind kind) {
		return switch (this) {
			case BALANCER -> List.of(ROOM, SERVER);
			case LIMITER -> List.of(BALANCER, ROOM, SERVER);
			case ROOM -> List.of(SERVER);
			case SERVER -> switch (kind) {
				case READ -> List.of(FEED, BREAKER, SHARDER, REPLICA, DATABASE);
				case SEARCH -> List.of(SEARCH_INDEX, BREAKER, SHARDER, REPLICA, DATABASE);
				case NEARBY -> List.of(GEO_INDEX, BREAKER, SHARDER, REPLICA, DATABASE);
				case WRITE -> List.of(BREAKER, SHARDER, DATABASE);
				case STATIC -> List.of(FILES);
				case TASK -> List.of(QUEUE);
			};
			case BREAKER -> switch (kind) {
				case READ, SEARCH, NEARBY -> List.of(SHARDER, REPLICA, DATABASE);
				case WRITE -> List.of(SHARDER, DATABASE);
				case STATIC, TASK -> List.of();
			};
			case SHARDER -> kind.looksUp() || kind == Kind.WRITE ? List.of(DATABASE) : List.of();
			case CDN -> kind == Kind.STATIC ? List.of(ROUTER, FILES, SHEDDER, BALANCER, SERVER) : List.of(ROUTER, SHEDDER, BALANCER, SERVER);
			// What is behind these is the first region. A router chooses between that and the other regions itself.
			case ROUTER -> List.of(SHEDDER, LIMITER, BALANCER, SERVER);
			case PACER -> List.of(ROUTER, SHEDDER, LIMITER, BALANCER, SERVER);
			case SHEDDER -> List.of(LIMITER, BALANCER, SERVER);
			default -> List.of();
		};
	}

	/** Whether a server asks it first, and asks others with what it gets. */
	boolean comesFirst() {
		return this == CACHE || this == ISSUER || this == KEYS;
	}

	/** Whether it sends something to everyone behind it. The others ask the first in {@link #asks} that is there. */
	boolean sharesOut() {
		return this == BALANCER || this == LIMITER;
	}

	/** Whether it only helps the component in front of it, and never gets a request. */
	public boolean isHelper() {
		return this == CHECKER || this == SCALER || this == KEEPER;
	}

	/** Whether it answers from a copy of what a database has, and is no use without one. */
	public boolean copiesDatabase() {
		return this == REPLICA || isIndex() || this == REGION;
	}

	/** Whether it keeps the records in an order of its own, for one kind of question. */
	public boolean isIndex() {
		return this == SEARCH_INDEX || this == GEO_INDEX || this == FEED;
	}

	/** Whether it is in the first region, and gone when that is. */
	boolean isInFirstRegion() {
		return this != CDN && this != ROUTER && this != REGION && this != PACER;
	}

	/** Whether there can only be one, so nobody could prepare for losing it. */
	public boolean isAlone() {
		return this == SHARDER || this == ROUTER || this == PACER;
	}

	/** Whether it is no use without another component behind it. */
	boolean needsNext() {
		return this == BALANCER || this == SERVER || this == CDN || this == QUEUE || this == LIMITER || this == ROOM
				|| this == SHARDER || this == BREAKER || this == ROUTER || this == PACER || this == SHEDDER;
	}
}
