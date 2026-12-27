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
 * @param healthCheckSeconds how long it takes to notice that a component behind it died or came back
 * @param holds items a cache or CDN has room for, or tasks a queue has room for, 0 if it holds nothing
 * @param copyPerSecond writes a replica can copy from its database each second, 0 if it copies nothing
 * @param work how many ordinary requests' worth of work one request of a kind is, for kinds that are not 1.
 * Only counts when it does the work itself instead of handing it on
 * @param admits for a rate limiter, requests a second it lets through from one caller. For a checkout queue, writes a
 * second it lets through from everyone together. 0 for other components
 * @param inOrder whether a checkout queue lets in whoever came first. If not, everyone waiting has the same chance
 * @param combines whether one query answers everyone who asks for the same thing at that moment. For a cache or sharding
 * @param waitsForCopy whether sharding sends nothing to a new database before it has a full copy of its records
 */
public record Component(String type, Role role, int cost, double capacity, double delayMs, int slots,
		int healthCheckSeconds, int holds, double copyPerSecond, Map<Kind, Double> work, double admits, boolean inOrder,
		boolean combines, boolean waitsForCopy, List<String> connectsTo) {
}
