package game.search;

import java.util.Comparator;
import java.util.List;
import java.util.Random;

import game.engine.Balance;
import game.engine.Balance.BotLevel;
import game.engine.Components;
import game.engine.Design;
import game.engine.Engine;
import game.engine.Problem;
import game.engine.Result;

/** An opponent that tries changes in the simulation and keeps what helps. A stronger one tries more. */
public final class Bot {

	/** Ideas after which it begins again from the start, because small changes can lead into a dead end. */
	private static final int FRESH_START = 20;

	private static final Comparator<Result> CHEAPER = Comparator.comparingInt(result -> result.overall().cost());

	/** Saving first would sell the room a rush needs, once the score cannot get any higher. */
	private static final Comparator<Result> FASTER = Comparator
		.comparing((Result result) -> result.overall().p99DelayMs(), Comparator.nullsLast(Comparator.naturalOrder()))
		.thenComparing(CHEAPER);

	private final Engine engine;

	private final Components components;

	private final int worthwhile;

	public Bot(Engine engine, Components components, Balance balance) {
		this.engine = engine;
		this.components = components;
		this.worthwhile = balance.casual().worthwhile();
	}

	/**
	 * The same input always gives the same design, and every step on the way is one a player could have submitted. An idea
	 * is one or two changes. First it looks for one that clearly helps, and only then for smaller gains. Without one it
	 * hands in the cheapest board that is just as good, because paying for next to nothing loses a match.
	 *
	 * @param known only what a player has been told, so a bot cannot prepare for the hidden parts either
	 */
	public Design build(Design start, Problem known, long seed, BotLevel strength) {
		Moves moves = new Moves(components, known);
		Random random = new Random(seed);
		Result first = engine.run(start, known, seed);
		Design best = start;
		Result bestResult = first;
		Design current = start;
		Result reached = first;
		boolean found = false;
		int left = strength.patience();
		int sinceStart = 0;
		while (left > 0) {
			if (sinceStart == FRESH_START) {
				current = start;
				reached = first;
				sinceStart = 0;
			}
			Design changed = change(current, moves, random);
			if (random.nextBoolean()) {
				// Some ideas only work together, such as a second server and the load balancer in front of it.
				changed = change(changed, moves, random);
			}
			left--;
			sinceStart++;
			Result result = engine.run(changed, known, seed);
			if (isBetter(result, reached, strength)) {
				current = changed;
				reached = result;
			}
			int gain = reached.score().total() - first.score().total();
			boolean cheaper = reached.overall().cost() < bestResult.overall().cost();
			if (!found && gain >= worthwhile) {
				found = true;
				left = strength.tries();
				sinceStart = 0;
				best = current;
				bestResult = reached;
			}
			else if (found ? isBetter(reached, bestResult, strength) : cheaper) {
				best = current;
				bestResult = reached;
			}
		}
		return best;
	}

	private static Design change(Design design, Moves moves, Random random) {
		List<Change> all = moves.from(design);
		return all.isEmpty() ? design : all.get(random.nextInt(all.size())).design();
	}

	private static boolean isBetter(Result result, Result than, BotLevel strength) {
		int gain = result.score().total() - than.score().total();
		return gain > 0 || gain == 0 && (Boolean.TRUE.equals(strength.comparesDelay()) ? FASTER : CHEAPER).compare(result, than) < 0;
	}
}
