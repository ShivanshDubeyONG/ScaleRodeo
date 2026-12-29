package game.engine;

import java.util.List;
import java.util.Map;

import game.engine.Problem.Kind;

/**
 * One entry of components.json.
 *
 * @param capacity requests per second. For a database or replica, queries per second. For a worker, tasks per second
 * @param delayMs delay with no load
 * @param slots requests it can hold open while waiting on the next component, 0 for no limit
 * @param healthCheckSeconds how long it takes to notice that a component behind it died or came back. For a standby, how long
 * the other one has to be out of reach before it takes over. For a region, how long it takes to start, 0 if it always runs
 * @param holds items a cache or CDN has room for, or tasks a queue has room for, 0 if it holds nothing
 * @param copyPerSecond writes a replica, index, standby or region can copy from its database each second, 0 if it copies nothing
 * @param work how many ordinary requests' worth of work one request of a kind is, for kinds that are not 1.
 * Only counts when it does the work itself instead of handing it on
 * @param admits for a rate limiter, requests a second it lets through from one caller. For a checkout queue, writes a
 * second it lets through from everyone together. 0 for other components
 * @param inOrder whether a checkout queue lets in whoever came first. If not, everyone waiting has the same chance
 * @param combines whether one query answers everyone who asks for the same thing at that moment. For a cache or sharding
 * @param waitsForCopy whether sharding sends nothing to a new database before it has a full copy of its records. For a
 * standby, whether a write only counts once it has it too
 * @param special null for most
 */
public record Component(String type, Role role, int cost, double capacity, double delayMs, int slots,
		int healthCheckSeconds, int holds, double copyPerSecond, Map<Kind, Double> work, double admits, boolean inOrder,
		boolean combines, boolean waitsForCopy, List<String> connectsTo, Special special) {

	public Component(String type, Role role, int cost, double capacity, double delayMs, int slots, int healthCheckSeconds, int holds, double copyPerSecond,
			Map<Kind, Double> work, double admits, boolean inOrder, boolean combines, boolean waitsForCopy, List<String> connectsTo) {
		this(type, role, cost, capacity, delayMs, slots, healthCheckSeconds, holds, copyPerSecond, work, admits, inOrder, combines, waitsForCopy, connectsTo, null);
	}

	/**
	 * What only one kind of component does. Everything here is null for the others.
	 *
	 * @param scaling how it adds servers
	 * @param retryAfter seconds before each next try. Whoever has had them all gives up
	 * @param spread whether tries are spread over that time, instead of all coming at the end of it
	 * @param forgets whether it loses what it knows when it goes down
	 * @param mostFollowers accounts with more than this are left out of the feeds it builds, null to leave nobody out
	 */
	public record Special(Scaling scaling, List<Integer> retryAfter, Boolean spread, Boolean forgets, Integer mostFollowers) {
	}

	/**
	 * @param signal what it goes by
	 * @param least fewest servers for each one on the board
	 * @param most most servers for each one on the board
	 * @param startSeconds how long new servers take to start
	 */
	public record Scaling(Signal signal, double least, double most, int startSeconds) {
	}

	/** BUSY counts requests that only wait for an answer from somewhere else. CPU does not. CLOCK has everything ready before the start. */
	public enum Signal {
		BUSY, CPU, CLOCK
	}
}
