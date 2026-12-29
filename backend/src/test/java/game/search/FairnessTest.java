package game.search;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.Arrays;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.stream.LongStream;
import java.util.stream.Stream;

import org.junit.jupiter.api.Test;
import org.springframework.core.io.ClassPathResource;

import game.engine.Attacks;
import game.engine.Attacks.Attack;
import game.engine.Balance;
import game.engine.Balance.Arena;
import game.engine.Balance.BotLevel;
import game.engine.Components;
import game.engine.Design;
import game.engine.Engine;
import game.engine.Problem;
import game.engine.Result;
import game.problem.Cases;
import game.problem.Level;
import game.problem.Mode;
import tools.jackson.databind.json.JsonMapper;

/**
 * The fairness check of MVP.md: equal bots play each other, and only one of them has Big Cache. Run it with
 * {@code -Dfairness.seeds=200} for the numbers in PLAN.md.
 *
 * <p>Both plan two whole matches and hand in the plan that does better in practice. Without Big Cache both plans have Basic
 * Cache on offer. With it, the second one has Big Cache there instead. So they think equally long, and only what they can
 * choose from differs. Then they swap sides, which swaps the ideas they get.
 *
 * <p>A second bot with Big Cache has that plan on top of the two others. It thinks longer, so it does better than Big Cache
 * alone would make it.
 */
class FairnessTest {

	private static final int SEEDS = Integer.getInteger("fairness.seeds", 25);

	/** These bots plan far more, so by default there are only enough to see that it works. */
	private static final int UPPER_SEEDS = Integer.getInteger("fairness.upper", 4);

	/** The same for Arena 6 with attacks, which came closest to the limit without them. */
	private static final int ATTACKED_SEEDS = Integer.getInteger("fairness.attacked", 25);

	private static final double MOST = 0.55;

	private record Plan(Design design, int score, int cost) {
	}

	/** Wins, losses and draws of the bot that has Big Cache, and how often it used it. */
	private record Tally(int wins, int losses, int draws, int used) {

		static Tally of(Plan mine, Plan theirs, int tieWithin) {
			return of(mine, Math.abs(mine.score - theirs.score) > tieWithin ? mine.score - theirs.score : theirs.cost - mine.cost);
		}

		static Tally of(Plan mine, int better) {
			return new Tally(better > 0 ? 1 : 0, better < 0 ? 1 : 0, better == 0 ? 1 : 0, mine.design.nodes().stream().anyMatch(node -> node.type().equals("big-cache")) ? 1 : 0);
		}

		Tally plus(Tally other) {
			return new Tally(wins + other.wins, losses + other.losses, draws + other.draws, used + other.used);
		}

		double rate() {
			return (wins + 0.5 * draws) / (wins + losses + draws);
		}

		@Override
		public String toString() {
			return String.format(Locale.ENGLISH, "%d wins, %d losses, %d draws, rate %.1f%%, Big Cache in %d", wins, losses, draws, rate() * 100, used);
		}
	}

	private static final Tally NONE = new Tally(0, 0, 0, 0);

	/** @param attacked the equal bots again, with the score of the whole match. Empty if that is not measured */
	private record Both(Tally equal, Tally longer, Tally attacked) {

		private static final Both NOTHING = new Both(NONE, NONE, NONE);

		Both plus(Both other) {
			return new Both(equal.plus(other.equal), longer.plus(other.longer), attacked.plus(other.attacked));
		}

		@Override
		public String toString() {
			return equal + ". Thinking longer: " + longer + (attacked.equals(NONE) ? "" : ". With attacks: " + attacked);
		}
	}

	private final JsonMapper json = new JsonMapper();

	private final Components components = json.readValue(read("components.json"), Components.class);

	private final Balance balance = json.readValue(read("balance.json"), Balance.class);

	private final Engine engine = new Engine(components, balance);

	private final Bot bot = new Bot(engine, components, balance);

	private final Attacks attacks = new Attacks(engine, components, balance);

	private static byte[] read(String file) {
		try {
			return new ClassPathResource(file).getContentAsByteArray();
		}
		catch (java.io.IOException missing) {
			throw new java.io.UncheckedIOException(missing);
		}
	}

	@Test
	void bigCacheWinsNoMoreThanItMay() throws Exception {
		List<Level> cases = casesWithCaches().filter(level -> level.chapter() == 3).toList();
		assertThat(cases).hasSize(2);
		assertFair(check(cases, SEEDS, false).equal);
	}

	/** Measured on its own, so the numbers of Arena 3 stay comparable with those from before there were more arenas. */
	@Test
	void norDoesItInTheUpperArenas() throws Exception {
		List<Level> cases = casesWithCaches().filter(level -> level.chapter() > 3).toList();
		assertThat(cases).isNotEmpty();
		assertFair(check(cases, UPPER_SEEDS, false).equal);
	}

	/**
	 * Whole matches. Each bot attacks the other's design like a Ranked bot of its strength does. Scores within the tie band
	 * count as a draw. In the game quick-fire decides those, which has nothing to do with what a player owns.
	 */
	@Test
	void norDoesItUnderAttackInArenaSix() throws Exception {
		List<Level> cases = casesWithCaches().filter(level -> level.chapter() == 6).toList();
		assertThat(cases).hasSize(1);
		assertFair(check(cases, ATTACKED_SEEDS, true).attacked);
	}

	private Stream<Level> casesWithCaches() throws Exception {
		return new Cases(json, components).of(Mode.RANKED)
			.stream()
			.filter(level -> balance.ranked().arena(level.chapter()).picks() > 0 && level.offered().contains(balance.crate().insteadOf()));
	}

	private Both check(List<Level> cases, int seeds, boolean attacked) {
		Both all = Both.NOTHING;
		for (Level level : cases) {
			Both here = Both.NOTHING;
			for (BotLevel strength : balance.ranked().arena(level.chapter()).bots()) {
				Both each = LongStream.range(0, seeds).parallel().mapToObj(number -> match(level, strength, number, attacked)).reduce(Both.NOTHING, Both::plus);
				System.out.printf("%s, bots from %d: %s%n", level.id(), strength.from(), each);
				here = here.plus(each);
			}
			System.out.printf("%s: %s%n", level.id(), here);
			all = all.plus(here);
		}
		System.out.printf("Overall: %s%n", all);
		return all;
	}

	private static void assertFair(Tally tally) {
		assertThat(tally.used).as("it does choose Big Cache").isPositive();
		assertThat(tally.rate()).isLessThanOrEqualTo(MOST);
	}

	/** One seed for the traffic, and the match twice, once from each side. */
	private Both match(Level level, BotLevel strength, long number, boolean attacked) {
		Problem basic = level.known();
		Problem big = level.offering(level.offered().stream().map(type -> type.equals(balance.crate().insteadOf()) ? balance.crate().gives() : type).toList()).known();
		Plan[] with = new Plan[2];
		Plan[] longer = new Plan[2];
		Plan[] without = new Plan[2];
		for (int side = 0; side < 2; side++) {
			long first = seed(4 * number + 2 * side + 1_000_003);
			long second = first + 7919;
			Plan one = plan(level, basic, first, strength);
			Plan two = plan(level, basic, second, strength);
			Plan three = plan(level, big, second, strength);
			long traffic = seed(number);
			with[side] = test(better(one, three), level, traffic);
			longer[side] = test(better(one, two, three), level, traffic);
			without[side] = test(better(one, two), level, traffic);
		}
		int tie = balance.casual().tieWithin();
		return new Both(Tally.of(with[0], without[1], tie).plus(Tally.of(with[1], without[0], tie)),
				Tally.of(longer[0], without[1], tie).plus(Tally.of(longer[1], without[0], tie)),
				attacked ? whole(with[0], without[1], level, strength, seed(number)).plus(whole(with[1], without[0], level, strength, seed(number))) : NONE);
	}

	/** The rest of a match, once both designs are in. */
	private Tally whole(Plan mine, Plan theirs, Level level, BotLevel strength, long traffic) {
		int lead = attacked(mine, level, strength, traffic) - attacked(theirs, level, strength, traffic);
		return Tally.of(mine, Math.abs(lead) > balance.casual().tieWithin() ? lead : 0);
	}

	/** The final score of a design, after a bot of the same strength has chosen what to do to it. */
	private int attacked(Plan plan, Level level, BotLevel strength, long traffic) {
		Arena arena = balance.ranked().arena(level.chapter());
		int rating = Math.max(strength.from(), arena.fromRating() - balance.ranked().dropBelow()); // the lowest that still plays here
		List<Attack> chosen = attacks.bot(plan.design, level.known(), arena.attacks(), traffic, balance.attacks().botFor(rating).looksAt());
		return attacks.total(engine.run(plan.design, level.complete(), traffic), attacks.run(plan.design, level.complete(), traffic, chosen));
	}

	private static long seed(long number) {
		return number * 7919 + 13; // seeds next to each other start alike
	}

	/** A match as a Ranked bot plays it, with how it does in practice. */
	private Plan plan(Level level, Problem known, long seed, BotLevel strength) {
		Design design = bot.play(level.startingDesign(), known, balance.ranked().arena(level.chapter()).picks(), balance.ranked().free(), seed, strength);
		return ran(design, engine.run(design, known, seed));
	}

	private Plan test(Plan plan, Level level, long traffic) {
		return ran(plan.design, engine.run(plan.design, level.complete(), traffic));
	}

	private static Plan ran(Design design, Result result) {
		return new Plan(design, result.score().total(), result.overall().cost());
	}

	private static Plan better(Plan... plans) {
		return Arrays.stream(plans).min(Comparator.comparingInt(Plan::score).reversed().thenComparingInt(Plan::cost)).orElseThrow();
	}
}
