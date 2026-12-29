package game.search;

import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.List;
import java.util.Random;
import java.util.function.Predicate;
import java.util.stream.IntStream;
import java.util.stream.Stream;

import game.engine.Balance;
import game.engine.Balance.BotLevel;
import game.engine.Components;
import game.engine.Design;
import game.engine.Design.Link;
import game.engine.Design.Node;
import game.engine.Engine;
import game.engine.Problem;
import game.engine.Result;
import game.engine.Result.Second;

/** An opponent that tries changes in the simulation and keeps what helps. A stronger one tries more. */
public final class Bot {

	/** Ideas after which it begins again from the start, because small changes can lead into a dead end. */
	private static final int FRESH_START = 20;

	/** A second server can help a lot and still leave the score at 0. The test shows how many more requests got an answer. */
	private static final Comparator<Result> ANSWERS_MORE = Comparator
		.comparingDouble((Result result) -> result.overall().goodShare())
		.thenComparing(Comparator.comparingDouble(Bot::failed).reversed());

	private static final Comparator<Result> BETTER = Comparator.comparingInt((Result result) -> result.score().total())
		.thenComparing(ANSWERS_MORE);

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
	 * A whole match: it picks components if players have to, and then builds with those.
	 *
	 * @param start an empty board if players begin with nothing
	 * @param known all components on offer, and only what a player has been told
	 * @param picks how many components to pick, 0 if everything on offer can be used
	 * @param free components that everyone has without picking them
	 */
	public Design play(Design start, Problem known, int picks, List<String> free, long seed, BotLevel strength) {
		Design first = start.nodes().isEmpty() ? smallest(free) : start;
		if (picks == 0) {
			return build(first, known, seed, strength);
		}
		Design plan = plan(first, known, free, picks, seed, strength);
		List<String> own = pick(plan, known, free, picks, seed);
		return build(strength.plans() == null ? first : plan, known.offering(Stream.concat(free.stream(), own.stream()).toList()), seed, strength);
	}

	/**
	 * The same input always gives the same design, and every step on the way is one a player could have submitted. An idea
	 * is a few changes at once. First it looks for one that clearly helps, and only then for smaller gains. Without one it
	 * hands in the cheapest board that is just as good, because paying for next to nothing loses a match.
	 *
	 * @param known only what a player has been told, so a bot cannot prepare for the hidden parts either
	 */
	public Design build(Design start, Problem known, long seed, BotLevel strength) {
		return search(start, known, seed, strength, design -> true);
	}

	/**
	 * Thinks of a system before it picks components. There is little time, so it stops at the first one that clearly helps,
	 * with never more components than it may pick. For a big case it thinks of a few and keeps the best.
	 */
	Design plan(Design start, Problem known, List<String> free, int most, long seed, BotLevel strength) {
		BotLevel hurried = new BotLevel(strength.from(), strength.patience(), 0, strength.comparesDelay(), strength.stepByStep(), strength.atOnce(), null);
		int plans = strength.plans() == null ? 1 : strength.plans();
		return IntStream.range(0, plans)
			.mapToObj(plan -> search(start, known, seed + plan, hurried, design -> toPick(design, free).size() <= most))
			.max(Comparator.comparing(design -> engine.run(design, known, seed), BETTER))
			.orElseThrow();
	}

	/** Takes what the plan needs. The rest is a guess. */
	static List<String> pick(Design plan, Problem known, List<String> free, int most, long seed) {
		List<String> picks = new ArrayList<>(toPick(plan, free));
		List<String> others = new ArrayList<>(known.offered());
		others.removeAll(free);
		others.removeAll(picks);
		Collections.shuffle(others, new Random(seed));
		picks.addAll(others.subList(0, most - picks.size()));
		return picks;
	}

	private static List<String> toPick(Design design, List<String> free) {
		return design.nodes().stream().map(Node::type).distinct().filter(type -> !free.contains(type)).toList();
	}

	/** The smallest system there is, for a case that begins with an empty board: one of each of these, in a row. */
	private static Design smallest(List<String> types) {
		List<Node> nodes = new ArrayList<>();
		List<Link> links = new ArrayList<>();
		String before = Design.USERS;
		for (String type : types) {
			Node node = new Node(type + "-1", type);
			nodes.add(node);
			links.add(new Link(before, node.id()));
			before = node.id();
		}
		return new Design(nodes, links);
	}

	private Design search(Design start, Problem known, long seed, BotLevel strength, Predicate<Design> allowed) {
		Moves moves = new Moves(components, known);
		boolean stepByStep = isTrue(strength.stepByStep());
		int atOnce = strength.atOnce() == null ? 2 : strength.atOnce();
		Random random = new Random(seed);
		Result first = engine.run(start, known, seed);
		Design best = start;
		Result bestResult = first;
		Design current = start;
		List<Change> around = null;
		Result reached = first;
		boolean found = false;
		int left = strength.patience();
		int sinceStart = 0;
		while (left > 0) {
			if (sinceStart == FRESH_START) {
				current = start;
				around = null;
				reached = first;
				sinceStart = 0;
			}
			if (around == null) {
				around = changes(current, moves, allowed, stepByStep);
			}
			Design changed = any(around, current, random);
			for (int more = 1; more < atOnce && random.nextBoolean(); more++) {
				// Some ideas only work together, such as a second server and the load balancer in front of it.
				changed = any(changes(changed, moves, allowed, stepByStep), changed, random);
			}
			left--;
			sinceStart++;
			Result result = engine.run(changed, known, seed);
			if (isBetter(result, reached, strength)) {
				current = changed;
				around = null;
				reached = result;
				if (stepByStep) {
					sinceStart = 0;
				}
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

	private static List<Change> changes(Design design, Moves moves, Predicate<Design> allowed, boolean pairs) {
		return Stream.concat(moves.from(design).stream(), pairs ? moves.pairs(design).stream() : Stream.empty())
			.filter(change -> allowed.test(change.design()))
			.toList();
	}

	private static Design any(List<Change> changes, Design design, Random random) {
		return changes.isEmpty() ? design : changes.get(random.nextInt(changes.size())).design();
	}

	private static boolean isBetter(Result result, Result than, BotLevel strength) {
		int gain = result.score().total() - than.score().total();
		if (gain == 0 && isTrue(strength.stepByStep()) && !than.overall().goalMet()) {
			gain = ANSWERS_MORE.compare(result, than);
		}
		return gain > 0 || gain == 0 && (isTrue(strength.comparesDelay()) ? FASTER : CHEAPER).compare(result, than) < 0;
	}

	private static double failed(Result result) {
		return result.timeline().stream().mapToDouble(Second::failed).sum();
	}

	private static boolean isTrue(Boolean setting) {
		return Boolean.TRUE.equals(setting);
	}
}
