package game.engine;

import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.List;
import java.util.Random;
import java.util.stream.IntStream;
import java.util.stream.Stream;

import game.engine.Design.Link;
import game.engine.Design.Node;
import game.engine.Problem.Effect;
import game.engine.Problem.Failure;
import game.engine.Result.Second;

/** What players do to each other's designs. The engine runs it like any other failure. */
public final class Attacks {

	/** @param node what it hits, null for one that hits the traffic */
	public record Attack(Effect effect, String node) {
	}

	private final Engine engine;

	private final Components components;

	private final Balance balance;

	public Attacks(Engine engine, Components components, Balance balance) {
		this.engine = engine;
		this.components = components;
		this.balance = balance;
	}

	/**
	 * Every attack this design can get. Nobody can have a second entrance or a second sharding, so those cannot be killed.
	 */
	public List<Attack> on(Design design) {
		List<Attack> all = new ArrayList<>(List.of(new Attack(Effect.SPIKE, null), new Attack(Effect.HOT_KEY, null)));
		for (Node node : design.nodes()) {
			Role role = components.find(node.type()).role();
			if (!role.isAlone() && !design.links().contains(new Link(Design.USERS, node.id()))) {
				all.add(new Attack(Effect.KILL, node.id()));
			}
			if (role == Role.DATABASE) {
				all.add(new Attack(Effect.SLOW, node.id()));
			}
		}
		return List.copyOf(all);
	}

	/** The final test once more with these attacks, one after the other, in place of the failures built into the case. */
	public Result run(Design design, Problem complete, long seed, List<Attack> attacks) {
		return engine.run(design, complete.failing(failures(design, complete, attacks)), seed);
	}

	private List<Failure> failures(Design design, Problem problem, List<Attack> attacks) {
		Balance.Attacks rules = balance.attacks();
		List<Failure> failures = new ArrayList<>();
		for (int i = 0; i < attacks.size(); i++) {
			Attack attack = attacks.get(i);
			int from = from(i, problem.seconds());
			String type = design.nodes().stream().filter(node -> node.id().equals(attack.node())).map(Node::type).findFirst().orElse(null);
			double strength = switch (attack.effect()) {
				case SPIKE -> rules.spikeTimes();
				case HOT_KEY -> rules.hotKeyShare();
				case SLOW -> rules.slowBy();
				default -> 1;
			};
			failures.add(new Failure(attack.effect(), type, from, from + rules.lastsSeconds(), strength, attack.node()));
		}
		return failures;
	}

	/** The second in which the attack at this place in the list begins. */
	public int from(int place, int seconds) {
		return (int) (balance.attacks().from().get(place) * seconds);
	}

	/** Share of requests that got a good answer while the attack at this place in the list went on. */
	public double survived(Result attacked, int place) {
		int from = from(place, attacked.timeline().size());
		double good = 0;
		double all = 0;
		for (Second second : attacked.timeline().subList(from, from + balance.attacks().lastsSeconds())) {
			good += second.good();
			all += second.good() + second.late() + second.old() + second.twice() + second.failed() + second.unfair();
		}
		return all == 0 ? 1 : good / all;
	}

	/** Points for surviving, out of {@link Balance.Attacks#points}. Every attack counts the same, however much traffic there was meanwhile. */
	public double points(Result attacked) {
		int attacks = balance.attacks().from().size();
		return balance.attacks().points() * IntStream.range(0, attacks).mapToDouble(place -> survived(attacked, place)).sum() / attacks;
	}

	/** The score of the whole match: the final test and the attacks, out of 100. */
	public int total(Result built, Result attacked) {
		Result.Score score = built.score();
		double share = 1 - balance.attacks().points() / 100.0;
		return (int) StrictMath.round(share * (score.goalPoints() + score.costPoints() + score.failurePoints()) + points(attacked));
	}

	/** What is still missing is drawn. The same seed always draws the same. */
	public List<Attack> complete(List<Attack> chosen, Design design, int count, long seed) {
		List<Attack> others = new ArrayList<>(on(design));
		others.removeAll(chosen);
		Collections.shuffle(others, new Random(seed));
		return Stream.concat(chosen.stream(), others.stream()).limit(count).toList();
	}

	/**
	 * What a bot chooses. It thinks some of them through with what a player knows, and takes those that hurt most.
	 *
	 * @param known only what players have been told
	 */
	public List<Attack> bot(Design design, Problem known, int count, long seed, int looksAt) {
		List<Attack> some = complete(List.of(), design, Math.max(count, looksAt), seed);
		return some.stream()
			.sorted(Comparator.comparingDouble(attack -> run(design, known, seed, List.of(attack)).overall().failureGoodShare()))
			.limit(count)
			.toList();
	}
}
