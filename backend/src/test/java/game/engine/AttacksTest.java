package game.engine;

import static game.engine.Fixtures.COMPONENTS;
import static game.engine.Fixtures.at;
import static game.engine.Fixtures.design;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.within;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.stream.Stream;

import org.junit.jupiter.api.Test;

import game.engine.Attacks.Attack;
import game.engine.Problem.Effect;
import game.engine.Problem.Failure;
import game.engine.Problem.Flow;
import game.engine.Problem.Kind;
import game.engine.Problem.Popular;
import game.engine.Result.Second;
import game.engine.Result.State;

/** What players do to each other's designs, and the two parts that Arena 4 adds against it. */
class AttacksTest {

	private static final Component BREAKER = part("circuit-breaker", Role.BREAKER, 0, List.of("database", "read-replica"));

	private static final Component CHECK = part("health-check", Role.CHECKER, 1, List.of());

	/** The usual parts, with links to the new ones. */
	private static final Components PARTS = new Components(COMPONENTS.entryPoints(), Stream.concat(
			COMPONENTS.components().stream().map(each -> switch (each.type()) {
				case "app-server" -> linked(each, "circuit-breaker");
				case "load-balancer" -> linked(each, "health-check");
				default -> each;
			}), Stream.of(BREAKER, CHECK)).toList());

	private static final Balance BALANCE = new Balance(60, 20, 20, 0.5, List.of(50, 70, 85), 0.7, 0.95, 0.95, 2000, 0.5, 0.95, null, null, null, null, null,
			null, new Balance.Attacks(60, 20, List.of(0.2, 0.6), 5, 2, 0.5, 4, List.of()), new Balance.Breaker(0.5, 0.1, 2), null, null, null, null, null);

	private static final Engine ENGINE = new Engine(PARTS, BALANCE);

	private static final Attacks ATTACKS = new Attacks(ENGINE, PARTS, BALANCE);

	private static final Design TWO = design("users>load-balancer-1", "load-balancer-1>app-server-1", "load-balancer-1>app-server-2",
			"app-server-1>database-1", "app-server-2>database-1");

	private static Component part(String type, Role role, int healthCheckSeconds, List<String> connectsTo) {
		return new Component(type, role, 10, 10_000, 1, 0, healthCheckSeconds, 0, 0, Map.of(), 0, false, false, false, connectsTo);
	}

	private static Component linked(Component part, String to) {
		List<String> all = new ArrayList<>(part.connectsTo());
		all.add(to);
		return new Component(part.type(), part.role(), part.cost(), part.capacity(), part.delayMs(), part.slots(), part.healthCheckSeconds(), part.holds(),
				part.copyPerSecond(), part.work(), part.admits(), part.inOrder(), part.combines(), part.waitsForCopy(), all);
	}

	private static Problem reads(double perSecond, Failure... failures) {
		return Fixtures.steady(perSecond, failures);
	}

	@Test
	void everyPartButTheEntranceAndShardingCanBeKilled() {
		Design design = design("users>load-balancer-1", "load-balancer-1>app-server-1", "app-server-1>sharding-1", "sharding-1>database-1", "sharding-1>database-2");
		assertThat(ATTACKS.on(design)).containsExactlyInAnyOrder(new Attack(Effect.SPIKE, null), new Attack(Effect.HOT_KEY, null),
				new Attack(Effect.KILL, "app-server-1"), new Attack(Effect.KILL, "database-1"), new Attack(Effect.KILL, "database-2"),
				new Attack(Effect.SLOW, "database-1"), new Attack(Effect.SLOW, "database-2"));
	}

	@Test
	void attacksComeOneAfterTheOtherInPlaceOfTheFailuresOfTheCase() {
		Problem complete = reads(50, new Failure(Effect.KILL, "database", 0, 30, 1));
		Result result = ATTACKS.run(TWO, complete, 1, List.of(new Attack(Effect.SPIKE, null), new Attack(Effect.KILL, "app-server-2")));
		assertThat(result.timeline().get(5).newRequests()).isEqualTo(50);
		assertThat(result.timeline().subList(6, 11)).allMatch(second -> second.newRequests() == 100 && second.failure());
		assertThat(result.timeline().get(11).newRequests()).isEqualTo(50);
		assertThat(at(result, 17, "app-server-2").state()).isNotEqualTo(State.DOWN);
		assertThat(at(result, 18, "app-server-2").state()).isEqualTo(State.DOWN);
		assertThat(at(result, 18, "app-server-1").state()).isNotEqualTo(State.DOWN);
		assertThat(at(result, 23, "app-server-2").state()).isNotEqualTo(State.DOWN);
		assertThat(at(result, 0, "database-1").state()).isNotEqualTo(State.DOWN);
	}

	@Test
	void theFinalScoreIsFourFifthsDesignAndOneFifthSurviving() {
		Problem problem = reads(50);
		Result built = ENGINE.run(TWO, problem, 1);
		Result calm = ATTACKS.run(TWO, problem, 1, List.of(new Attack(Effect.SPIKE, null), new Attack(Effect.HOT_KEY, null)));
		assertThat(ATTACKS.points(calm)).isEqualTo(20);
		assertThat(ATTACKS.total(built, calm)).isEqualTo((int) Math.round(0.8 * built.score().total() + 20));

		Result dead = ATTACKS.run(TWO, problem, 1, List.of(new Attack(Effect.KILL, "database-1"), new Attack(Effect.HOT_KEY, null)));
		assertThat(ATTACKS.survived(dead, 0)).isZero();
		assertThat(ATTACKS.survived(dead, 1)).isEqualTo(1);
		assertThat(ATTACKS.points(dead)).isEqualTo(10);
		assertThat(ATTACKS.run(TWO, problem, 1, List.of(new Attack(Effect.KILL, "database-1"), new Attack(Effect.HOT_KEY, null)))).isEqualTo(dead);
	}

	/** Half way through, nine of ten readers go home. Before that an attack hits far more requests than after. */
	@Test
	void bothAttacksCountTheSameHoweverMuchTrafficThereIs() {
		Attack spike = new Attack(Effect.SPIKE, null);
		Attack kill = new Attack(Effect.KILL, "database-1");
		Problem busyFirst = Fixtures.problem(Map.of(), 1, List.of(), new Flow(Kind.READ, 50, 0, 15), new Flow(Kind.READ, 5, 15, 30));
		Result largerSurvived = ATTACKS.run(TWO, busyFirst, 1, List.of(spike, kill));
		assertThat(requests(largerSurvived, 0)).isGreaterThan(10 * requests(largerSurvived, 1));
		assertThat(ATTACKS.survived(largerSurvived, 0)).isEqualTo(1);
		assertThat(ATTACKS.survived(largerSurvived, 1)).isZero();
		assertThat(ATTACKS.points(largerSurvived)).isEqualTo(10);

		Result smallerSurvived = ATTACKS.run(TWO, busyFirst, 1, List.of(kill, spike));
		assertThat(ATTACKS.survived(smallerSurvived, 0)).isZero();
		assertThat(ATTACKS.survived(smallerSurvived, 1)).isEqualTo(1);
		assertThat(ATTACKS.points(smallerSurvived)).isEqualTo(10);

		Result built = ENGINE.run(TWO, busyFirst, 1);
		assertThat(ATTACKS.total(built, largerSurvived)).isEqualTo(ATTACKS.total(built, smallerSurvived))
			.isEqualTo((int) Math.round(0.8 * (built.score().goalPoints() + built.score().costPoints() + built.score().failurePoints()) + 10));
	}

	private static double requests(Result result, int place) {
		int from = ATTACKS.from(place, 30);
		return result.timeline().subList(from, from + 5).stream().mapToDouble(Second::newRequests).sum();
	}

	@Test
	void missingAttacksAreDrawnAndAreTheSameEveryTime() {
		Attack chosen = new Attack(Effect.SLOW, "database-1");
		List<Attack> all = ATTACKS.complete(List.of(chosen), TWO, 2, 7);
		assertThat(all).hasSize(2).startsWith(chosen).doesNotHaveDuplicates().isEqualTo(ATTACKS.complete(List.of(chosen), TWO, 2, 7));
		assertThat(new HashSet<>(ATTACKS.on(TWO))).containsAll(all);
		assertThat(ATTACKS.complete(List.of(chosen, all.getLast()), TWO, 2, 9)).isEqualTo(all);
	}

	@Test
	void aBotThatLooksAtEverythingFindsWhatHurtsMost() {
		assertThat(ATTACKS.bot(TWO, reads(50), 1, 3, 99)).containsExactly(new Attack(Effect.KILL, "database-1"));
		assertThat(ATTACKS.bot(TWO, reads(50), 2, 3, 2)).hasSize(2).doesNotHaveDuplicates().isEqualTo(ATTACKS.bot(TWO, reads(50), 2, 3, 2));
	}

	/** The database takes 1000 a second, and 400 more ask for one record. A cache has that record after one second. */
	@Test
	void aCacheAnswersAHotKeyThatOneShardCannot() {
		Problem hot = Fixtures.problem(Map.of(Kind.READ, new Popular(0.5, 100)), 1, List.of(new Failure(Effect.HOT_KEY, null, 10, 20, 15)), new Flow(Kind.READ, 80, 0, 30));
		Design shards = design("users>app-server-1", "app-server-1>sharding-1", "sharding-1>database-1", "sharding-1>database-2");
		Result alone = big(shards).run(shards, hot, 1);
		double one = at(alone, 12, "database-1").received();
		double other = at(alone, 12, "database-2").received();
		assertThat(Math.max(one, other) - Math.min(one, other)).as("only one shard has the record").isGreaterThan(1000);
		Design cached = design("users>app-server-1", "app-server-1>cache-1", "app-server-1>sharding-1", "sharding-1>database-1", "sharding-1>database-2");
		Result with = big(cached).run(cached, hot, 1);
		assertThat(at(with, 12, "database-1").received() + at(with, 12, "database-2").received()).isLessThan(100);
		assertThat(with.timeline().get(12).good()).isGreaterThan(1200);
	}

	/** Servers with room to spare, so that what is behind them shows. */
	private static Engine big(Design design) {
		return new Engine(new Components(PARTS.entryPoints(), PARTS.components().stream().map(each -> each.role() == Role.SERVER || each.role() == Role.CACHE
				? new Component(each.type(), each.role(), each.cost(), 50_000, each.delayMs(), 0, 0, each.holds(), 0, Map.of(), 0, false, false, false, each.connectsTo())
				: each).toList()), BALANCE);
	}

	/** While a slow database holds up every server slot, files fail as well. With a breaker the servers keep their slots. */
	@Test
	void aCircuitBreakerKeepsTheRestAliveWhileTheDatabaseIsSlow() {
		Problem slow = new Problem(30, List.of(new Flow(Kind.READ, 30, 0, 30), new Flow(Kind.STATIC, 20, 0, 30)), 0, Map.of(), 1, 1, 0, 0, 0, 0,
				List.of(new Failure(Effect.SLOW, "database", 10, 20, 100)), 300, 0.95, 300, 200, List.of("app-server"), Map.of(), null, false);
		Design without = design("users>app-server-1", "app-server-1>database-1", "app-server-1>object-storage-1");
		Design with = design("users>app-server-1", "app-server-1>circuit-breaker-1", "circuit-breaker-1>database-1", "app-server-1>object-storage-1");
		Result held = ENGINE.run(without, slow, 1);
		Result kept = ENGINE.run(with, slow, 1);
		assertThat(held.timeline().get(17).good()).isLessThan(10);
		assertThat(kept.timeline().get(17).good()).as("all the files").isGreaterThan(19);
		assertThat(kept.timeline().get(17).failed()).as("most reads fail at once").isGreaterThan(20);
		assertThat(kept.timeline().get(27).good()).as("it closes again").isCloseTo(50, within(0.01));
	}

	@Test
	void aHealthCheckMakesALoadBalancerLookEverySecond() {
		Problem killed = reads(50, new Failure(Effect.KILL, "app-server", 10, 20, 1));
		List<String> links = List.of("users>load-balancer-1", "load-balancer-1>app-server-1", "load-balancer-1>app-server-2", "app-server-1>database-1",
				"app-server-2>database-1");
		Design with = design(Stream.concat(links.stream(), Stream.of("load-balancer-1>health-check-1")).toArray(String[]::new));
		assertThat(badSeconds(ENGINE.run(TWO, killed, 1))).isEqualTo(3);
		assertThat(badSeconds(ENGINE.run(with, killed, 1))).isEqualTo(1);
		assertThat(at(ENGINE.run(with, killed, 1), 5, "app-server-1").received()).as("no traffic goes to the check").isEqualTo(25);
	}

	private static long badSeconds(Result result) {
		return result.timeline().stream().filter(second -> second.failed() > 10).count();
	}
}
