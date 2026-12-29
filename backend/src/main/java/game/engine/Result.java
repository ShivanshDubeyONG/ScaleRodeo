package game.engine;

import java.util.List;

public record Result(Score score, Overall overall, List<Second> timeline) {

	public record Score(int total, int stars, double goalPoints, double costPoints, double failurePoints) {
	}

	/**
	 * @param goodShare share of good requests outside failure periods
	 * @param failureGoodShare share of good requests during failures, null if the run had none
	 * @param p99DelayMs 99% of answered requests were at least this fast, null if none were answered
	 * @param uptime share of seconds in which nearly all requests were answered
	 * @param longestWaitSeconds longest anyone waited in a line that has a time limit, null if there was no such line
	 */
	public record Overall(boolean goalMet, double goodShare, Double failureGoodShare, Double p99DelayMs, double uptime,
			Double longestWaitSeconds, int cost) {
	}

	/**
	 * @param newRequests sent by users this second
	 * @param retries sent again because they failed the second before
	 * @param good answered within the delay limit
	 * @param late answered, but over the delay limit
	 * @param old answered by a replica that was too far behind, or by a database that never got the record
	 * @param twice writes that were done a second time, because nothing knew they had been done before
	 * @param unfair answered in time, but let in out of turn
	 * @param limited turned away on purpose, because one caller sent more than its share. Not part of the score
	 * @param failure whether a built-in failure is active
	 */
	public record Second(int second, double newRequests, double retries, double good, double late, double old,
			double failed, double twice, double unfair, double limited, double delayMs, boolean failure, List<ComponentSecond> components) {
	}

	/**
	 * Received, errors and waiting are in the component's own unit of work: queries for a database, requests for most.
	 *
	 * @param capacity what it could handle this second, after slowdowns and time spent waiting on others
	 * @param load work in front of it divided by capacity, so over 1 is overloaded. For a queue, how full it is
	 * @param waiting work still in line when the second ended
	 * @param hitShare share of what a cache or CDN was asked for that it had, null for other components and when not asked
	 * @param behindSeconds how long a replica needs to catch up with its database, null for other components
	 * @param limited requests a rate limiter turned away on purpose, null for other components. Never part of errors
	 * @param line what happened in a line with a time limit, null for other components
	 * @param shard which records a database or its replica has, behind sharding. Null for other components
	 * @param ids what it has numbered. Null for components that number nothing
	 * @param size how many servers this one counts for, where something adds and removes them. Null for all others
	 * @param apart writes that it does not have, because another database took them while they could not reach each other.
	 * Null if there are none
	 */
	public record ComponentSecond(String id, String type, double received, double capacity, double load, double delayMs,
			double errors, double waiting, Double hitShare, Double behindSeconds,
			Double limited, Line line, State state, Shard shard, Ids ids, Double size, Double apart) {

		ComponentSecond(String id, String type, double received, double capacity, double load, double delayMs,
				double errors, double waiting, Double hitShare, Double behindSeconds, Double limited, Line line, State state) {
			this(id, type, received, capacity, load, delayMs, errors, waiting, hitShare, behindSeconds, limited, line, state,
					null, null, null, null);
		}

		ComponentSecond with(Double size, Double apart) {
			return new ComponentSecond(id, type, received, capacity, load, delayMs, errors, waiting, hitShare, behindSeconds,
					limited, line, state, shard, ids, size, apart);
		}

		ComponentSecond with(Shard shard) {
			return new ComponentSecond(id, type, received, capacity, load, delayMs, errors, waiting, hitShare, behindSeconds,
					limited, line, state, shard, ids, size, apart);
		}

		ComponentSecond with(Ids ids) {
			return new ComponentSecond(id, type, received, capacity, load, delayMs, errors, waiting, hitShare, behindSeconds,
					limited, line, state, shard, ids, size, apart);
		}
	}

	/**
	 * Ids are handed out as 1, 2, 3 and so on, by whoever this belongs to.
	 *
	 * @param generator number that an ID generator puts in front of its own, from 1. Null for a database, which has none
	 * @param last the last one it handed out
	 * @param taken writes refused this second, because another database had handed out the same one
	 */
	public record Ids(Integer generator, double last, double taken) {
	}

	/**
	 * Record number r belongs to shard r % of, counted from 0.
	 *
	 * @param number from 1
	 * @param of how many databases share the records
	 * @param busiest queries this second that were for popular records
	 * @param copied share of its records it has. Under 1 only while they move, or for good if the switch came too early
	 * @param inUse whether requests are sent to it yet
	 */
	public record Shard(int number, int of, double busiest, double copied, boolean inUse) {
	}

	/**
	 * @param letIn how much got its turn this second
	 * @param outOfTurn part of that which came too long after something still waiting. 0 where order does not matter
	 * @param gaveUp lost because it waited too long, or was still waiting when the test ended. Part of errors
	 * @param longestSeconds how long the oldest had been waiting
	 */
	public record Line(double letIn, double outOfTurn, double gaveUp, double longestSeconds) {
	}

	public enum State {
		IDLE, BUSY, STRUGGLING, DOWN
	}
}
