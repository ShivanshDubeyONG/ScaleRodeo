package game.search;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

import game.engine.Balance;
import game.engine.Components;
import game.engine.Design;
import game.engine.Design.Node;
import game.engine.Engine;
import game.engine.Problem;
import game.engine.Result;
import game.search.Review.Grade;
import game.search.Review.Mark;
import game.search.Review.Step;
import game.search.Review.Stronger;

/** Changes one thing, reruns the engine and compares. Every score in a review comes from a real run. */
public final class Reviewer {

	private record Tried(Change change, Result result) {

		int score() {
			return result.score().total();
		}
	}

	/** Highest score, then cheapest, then the simplest change, then by name, so the same design gets the same advice. */
	private static final Comparator<Tried> BEST_FIRST = Comparator.comparing(Tried::score)
		.reversed()
		.thenComparing(tried -> tried.result().overall().cost())
		.thenComparing(tried -> tried.change().kind())
		.thenComparing(tried -> tried.change().signature());

	private final Engine engine;

	private final Components components;

	private final Balance.Review limits;

	public Reviewer(Engine engine, Components components, Balance balance) {
		this.engine = engine;
		this.components = components;
		this.limits = balance.review();
	}

	/** @param result what the engine gave for this design, problem and seed */
	public Review review(Design design, Problem problem, long seed, Result result) {
		Moves moves = new Moves(components, problem);
		List<Step> steps = new ArrayList<>();
		Design current = design;
		Result reached = result;
		while (steps.size() < limits.steps()) {
			Tried best = null;
			for (Change change : moves.from(current)) {
				Tried tried = new Tried(change, engine.run(change.design(), problem, seed));
				if (tried.score() > reached.score().total() && (best == null || BEST_FIRST.compare(tried, best) < 0)) {
					best = tried;
				}
			}
			if (best == null) {
				break;
			}
			steps.add(new Step(best.change(), reached.score().total(), best.score()));
			current = best.change().design();
			reached = best.result();
		}

		return new Review(Bottlenecks.find(result, components, problem, limits), marks(design, problem, seed, result, moves),
				steps.isEmpty() ? null : steps.getFirst(),
				steps.isEmpty() ? null
						: new Stronger(List.copyOf(steps), current, reached.score().total(), reached.overall().cost()));
	}

	private List<Mark> marks(Design design, Problem problem, long seed, Result result, Moves moves) {
		List<Mark> marks = new ArrayList<>();
		for (Node node : design.nodes()) {
			Change removed = moves.remove(design, node);
			if (!moves.isLegal(removed)) {
				marks.add(new Mark(node.id(), null, null));
				continue;
			}
			int without = engine.run(removed.design(), problem, seed).score().total();
			marks.add(new Mark(node.id(), without, grade(without - result.score().total())));
		}
		return marks;
	}

	/** @param gain how much better the score is without the component */
	private Grade grade(int gain) {
		if (gain <= 0) {
			return -gain >= limits.bigChange() ? Grade.GREAT : Grade.GOOD;
		}
		return gain >= limits.bigChange() ? Grade.BLUNDER : Grade.MISTAKE;
	}
}
