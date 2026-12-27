package game.search;

import java.util.List;
import java.util.Random;

import game.engine.Components;
import game.engine.Design;
import game.engine.Engine;
import game.engine.Problem;
import game.engine.Result;

/** An opponent that tries changes in the simulation and keeps what helps. A stronger one tries more. */
public final class Bot {

	/** Ideas after which it begins again from the start, because small changes can lead into a dead end. */
	private static final int FRESH_START = 20;

	private final Engine engine;

	private final Components components;

	public Bot(Engine engine, Components components) {
		this.engine = engine;
		this.components = components;
	}

	/**
	 * The same input always gives the same design, and every step on the way is one a player could have submitted.
	 *
	 * @param known only what a player has been told, so a bot cannot prepare for the hidden parts either
	 * @param tries ideas it looks at, good or bad. Each is one or two changes
	 */
	public Design build(Design start, Problem known, long seed, int tries) {
		Moves moves = new Moves(components, known);
		Random random = new Random(seed);
		Result first = engine.run(start, known, seed);
		Design best = start;
		Result bestResult = first;
		Design current = start;
		Result reached = first;
		for (int i = 0; i < tries; i++) {
			if (i > 0 && i % FRESH_START == 0) {
				current = start;
				reached = first;
			}
			Design changed = change(current, moves, random);
			if (random.nextBoolean()) {
				// Some ideas only work together, such as a second server and the load balancer in front of it.
				changed = change(changed, moves, random);
			}
			Result result = engine.run(changed, known, seed);
			if (isBetter(result, reached)) {
				current = changed;
				reached = result;
			}
			if (isBetter(reached, bestResult)) {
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

	private static boolean isBetter(Result result, Result than) {
		int gain = result.score().total() - than.score().total();
		return gain > 0 || gain == 0 && result.overall().cost() < than.overall().cost();
	}
}
