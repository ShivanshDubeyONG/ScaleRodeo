package game.search;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import game.engine.Balance;
import game.engine.Components;
import game.engine.Design;
import game.engine.Design.Node;
import game.engine.Engine;
import game.engine.Problem;
import game.engine.Result;
import game.search.Review.Bottleneck;
import game.search.Review.Grade;
import game.search.Review.Mark;
import game.search.Review.Step;
import game.search.Review.Stronger;

/** Changes one thing, reruns the engine and compares. Every score in a review comes from a real run. */
public final class Reviewer {

	private record Points(int score, int cost) {

		static Points of(Result result) {
			return new Points(result.score().total(), result.overall().cost());
		}
	}

	private record Tried(Change change, Points points) {
	}

	/** Runs each design once, however many changes lead to it. */
	private final class Runs {

		private final Problem problem;

		private final long seed;

		private final Map<String, Points> done = new HashMap<>();

		Runs(Problem problem, long seed) {
			this.problem = problem;
			this.seed = seed;
		}

		Points of(Design design) {
			return done.computeIfAbsent(engine.shape(design, problem), shape -> Points.of(engine.run(design, problem, seed)));
		}
	}

	/** Highest score, then cheapest, then the simplest change, then by name, so the same design gets the same advice. */
	private static final Comparator<Tried> BEST_FIRST = Comparator.comparing((Tried tried) -> tried.points().score())
		.reversed()
		.thenComparing(tried -> tried.points().cost())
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

	/** The part of a review that needs no more runs. Null if nothing was lost. */
	public Bottleneck bottleneck(Result result, Problem problem) {
		return Bottlenecks.find(result, components, problem, limits);
	}

	/** @param result what the engine gave for this design, problem and seed */
	public Review review(Design design, Problem problem, long seed, Result result) {
		Moves moves = new Moves(components, problem);
		Runs runs = new Runs(problem, seed);
		List<Step> steps = new ArrayList<>();
		Design current = design;
		Points reached = Points.of(result);
		while (steps.size() < limits.steps()) {
			Tried best = null;
			for (Change change : moves.from(current)) {
				Tried tried = new Tried(change, runs.of(change.design()));
				if (tried.points().score() > reached.score() && (best == null || BEST_FIRST.compare(tried, best) < 0)) {
					best = tried;
				}
			}
			if (best == null) {
				break;
			}
			steps.add(new Step(best.change(), reached.score(), best.points().score()));
			current = best.change().design();
			reached = best.points();
		}

		return new Review(bottleneck(result, problem), marks(design, runs, result, moves),
				steps.isEmpty() ? null : steps.getFirst(),
				steps.isEmpty() ? null
						: new Stronger(List.copyOf(steps), current, reached.score(), reached.cost()));
	}

	private List<Mark> marks(Design design, Runs runs, Result result, Moves moves) {
		List<Mark> marks = new ArrayList<>();
		for (Node node : design.nodes()) {
			Change removed = moves.remove(design, node);
			if (!moves.isLegal(removed)) {
				marks.add(new Mark(node.id(), null, null));
				continue;
			}
			int without = runs.of(removed.design()).score();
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
