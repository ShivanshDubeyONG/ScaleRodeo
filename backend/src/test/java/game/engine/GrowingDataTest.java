package game.engine;

import static game.engine.Fixtures.BALANCE;
import static game.engine.Fixtures.COMPONENTS;
import static game.engine.Fixtures.ENGINE;
import static game.engine.Fixtures.at;
import static game.engine.Fixtures.design;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.offset;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.function.ToDoubleFunction;

import org.assertj.core.data.Offset;
import org.junit.jupiter.api.Test;

import game.engine.Design.Link;
import game.engine.Design.Node;
import game.engine.InvalidDesignException.Issue;
import game.engine.Problem.Effect;
import game.engine.Problem.Failure;
import game.engine.Problem.Flow;
import game.engine.Problem.Kind;
import game.engine.Problem.Move;
import game.engine.Problem.Popular;
import game.engine.Result.Second;
import game.engine.Result.Shard;

/** What chapter 3 adds: items that leave the cache, records split over databases, and records that move. */
class GrowingDataTest {

	private static final Offset<Double> TINY = offset(1e-9);

	private static final Flow READS = new Flow(Kind.READ, 80, 0, 30);

	private static final Flow WRITES = new Flow(Kind.WRITE, 10, 0, 30);

	private static final Map<Kind, Popular> ONE_FOR_ALL = Map.of(Kind.READ, new Popular(1, 1, 10));

	/** Database 1 has 1,000 records, and a new one can copy 100 a second. */
	private static final Move MOVE = new Move(List.of("database-1"), 1000, 100, 3, 1000);

	private static Problem problem(Map<Kind, Popular> popular, Move move, List<Failure> failures, Flow... flows) {
		return new Problem(30, List.of(flows), 0, popular, 1, 1, 0, 2, 0, 0, failures, 300, 0.95, 900, 100,
				COMPONENTS.components().stream().map(Component::type).toList(), Map.of(), move, false);
	}

	private static Result run(Design design, Problem problem) {
		return ENGINE.run(design, problem, 1);
	}

	/** One server, the given sharding, and databases behind it. */
	private static Design sharded(String sharder, int databases, String... more) {
		List<String> links = new ArrayList<>(List.of("users>app-server-1", "app-server-1>" + sharder));
		for (int i = 1; i <= databases; i++) {
			links.add(sharder + ">database-" + i);
		}
		links.addAll(List.of(more));
		return design(links.toArray(String[]::new));
	}

	private static double sum(Result result, ToDoubleFunction<Second> what) {
		return result.timeline().stream().mapToDouble(what).sum();
	}

	private static double received(Result result, int second, String id) {
		return at(result, second, id).received();
	}

	private static Shard shard(Result result, int second, String id) {
		return at(result, second, id).shard();
	}

	// An item that leaves the cache

	@Test
	void whenAPopularItemLeavesTheCacheEveryoneAsksTheDatabaseAtOnce() {
		Result result = run(design("users>app-server-1", "app-server-1>cache-1", "app-server-1>database-1"),
				problem(ONE_FOR_ALL, null, List.of(), READS));
		assertThat(received(result, 9, "database-1")).isZero();
		assertThat(received(result, 10, "database-1")).isEqualTo(80);
		assertThat(received(result, 11, "database-1")).isZero();
		assertThat(received(result, 20, "database-1")).isEqualTo(80);
	}

	@Test
	void aLeaseSendsOneRequestAndTheOthersGetItsAnswer() {
		Result result = run(design("users>app-server-1", "app-server-1>lease-cache-1", "app-server-1>database-1"),
				problem(ONE_FOR_ALL, null, List.of(), READS));
		assertThat(received(result, 10, "database-1")).isCloseTo(1, TINY);
		assertThat(received(result, 11, "database-1")).isZero();
		for (Second second : result.timeline()) {
			assertThat(second.good()).isCloseTo(80, TINY);
		}
		assertThat(result.timeline().get(10).delayMs()).as("everyone waits for the database")
			.isGreaterThan(result.timeline().get(9).delayMs() + 4.9);
	}

	@Test
	void serversShareOneLease() {
		Result result = run(design("users>load-balancer-1", "load-balancer-1>app-server-1", "load-balancer-1>app-server-2",
				"app-server-1>lease-cache-1", "app-server-2>lease-cache-1", "app-server-1>database-1",
				"app-server-2>database-1"), problem(ONE_FOR_ALL, null, List.of(), READS));
		assertThat(received(result, 10, "database-1")).isCloseTo(1, TINY);
	}

	@Test
	void ifTheOneFetchFailsEveryoneWaitingForItFails() {
		Result result = run(design("users>app-server-1", "app-server-1>lease-cache-1", "app-server-1>database-1"),
				problem(ONE_FOR_ALL, null, List.of(new Failure(Effect.KILL, "database", 10, 12, 1)), READS));
		assertThat(result.timeline().get(9).failed()).isZero();
		assertThat(result.timeline().get(10).failed()).isCloseTo(80, TINY);
		assertThat(result.timeline().get(16).good()).isCloseTo(80, TINY);
	}

	@Test
	void anItemThatNeverLeavesIsFetchedOnce() {
		Result result = run(design("users>app-server-1", "app-server-1>cache-1", "app-server-1>database-1"),
				problem(Map.of(Kind.READ, new Popular(1, 1)), null, List.of(), READS));
		assertThat(received(result, 0, "database-1")).isEqualTo(80);
		assertThat(sum(result, s -> at(result, s.second(), "database-1").received())).isLessThan(80.001);
	}

	// Records split over databases

	@Test
	void shardingGivesEveryDatabaseItsOwnRecords() {
		Result result = run(sharded("sharding-1", 3), problem(Map.of(), null, List.of(), READS, WRITES));
		for (int i = 1; i <= 3; i++) {
			assertThat(received(result, 5, "database-" + i)).isCloseTo(30, TINY);
			assertThat(shard(result, 5, "database-" + i)).isEqualTo(new Shard(i, 3, 0, 1, true));
		}
		assertThat(result.overall().goodShare()).isEqualTo(1);
	}

	@Test
	void oneBusyRecordFillsItsOwnShardAndLeavesTheOthersIdle() {
		Problem busy = problem(Map.of(Kind.READ, new Popular(0.6, 1)), null, List.of(), READS);
		Result result = run(sharded("sharding-1", 4), busy);
		assertThat(received(result, 5, "database-1")).isCloseTo(80 * (0.6 + 0.4 / 4), TINY);
		assertThat(received(result, 5, "database-2")).isCloseTo(80 * 0.4 / 4, TINY);
		assertThat(shard(result, 5, "database-1").busiest()).isCloseTo(48, TINY);
		assertThat(shard(result, 5, "database-2").busiest()).isZero();
		assertThat(received(run(sharded("sharding-1", 8), busy), 5, "database-1")).as("more shards do not split it")
			.isCloseTo(80 * (0.6 + 0.4 / 8), TINY);
	}

	/** Record r is on shard r % n, so five of them over two shards are three and two. */
	@Test
	void popularRecordsGoWhereTheirNumberSays() {
		Result result = run(sharded("sharding-1", 2), problem(Map.of(Kind.READ, new Popular(1, 5)), null, List.of(), READS));
		assertThat(received(result, 5, "database-1")).isCloseTo(48, TINY);
		assertThat(received(result, 5, "database-2")).isCloseTo(32, TINY);
	}

	@Test
	void aDataServiceAsksOnceForReadersOfTheSameRecord() {
		// 50 ms for a query, so at most 20 of them fit after each other in a second.
		Component slow = new Component("database", Role.DATABASE, 90, 1000, 50, 0, 0, 0, 0, Map.of(), 0, false, false, false,
				List.of("read-replica"));
		Components components = new Components(COMPONENTS.entryPoints(),
				COMPONENTS.components().stream().map(c -> c.type().equals("database") ? slow : c).toList());
		Problem busy = problem(Map.of(Kind.READ, new Popular(0.75, 1)), null, List.of(), READS);
		Result apart = new Engine(components, BALANCE).run(sharded("sharding-1", 2), busy, 1);
		Result together = new Engine(components, BALANCE).run(sharded("data-service-1", 2), busy, 1);
		assertThat(received(apart, 0, "database-1")).isCloseTo(70, TINY);
		assertThat(received(together, 0, "database-1")).isCloseTo(20 + 10, TINY);
		assertThat(received(together, 0, "database-2")).isCloseTo(received(apart, 0, "database-2"), TINY);
		assertThat(together.timeline().getFirst().good()).as("every reader gets an answer").isCloseTo(80, TINY);
	}

	@Test
	void aDataServiceCombinesReadersFromEveryServer() {
		Component slow = new Component("database", Role.DATABASE, 90, 1000, 50, 0, 0, 0, 0, Map.of(), 0, false, false, false,
				List.of());
		Components components = new Components(COMPONENTS.entryPoints(),
				COMPONENTS.components().stream().map(c -> c.type().equals("database") ? slow : c).toList());
		Result result = new Engine(components, BALANCE).run(design("users>load-balancer-1", "load-balancer-1>app-server-1",
				"load-balancer-1>app-server-2", "app-server-1>data-service-1", "app-server-2>data-service-1",
				"data-service-1>database-1"), problem(Map.of(Kind.READ, new Popular(1, 1)), null, List.of(), READS), 1);
		assertThat(received(result, 0, "database-1")).isCloseTo(20, TINY);
	}

	@Test
	void copiesOfTheBusyShardShareItsReadsAndCopiesOfAnotherDoNot() {
		Problem busy = problem(Map.of(Kind.READ, new Popular(0.6, 1)), null, List.of(), READS, WRITES);
		String[] behindOne = { "database-1>read-replica-1", "database-1>read-replica-2", "sharding-1>read-replica-1",
				"sharding-1>read-replica-2" };
		Result relieved = run(sharded("sharding-1", 2, behindOne), busy);
		assertThat(received(relieved, 5, "database-1")).isCloseTo(5, TINY);
		assertThat(received(relieved, 5, "read-replica-1")).isCloseTo(32, TINY);
		assertThat(received(relieved, 5, "database-2")).isCloseTo(16 + 5, TINY);
		assertThat(shard(relieved, 5, "read-replica-1").number()).isEqualTo(1);

		Result misplaced = run(sharded("sharding-1", 2, "database-2>read-replica-1", "sharding-1>read-replica-1"), busy);
		assertThat(received(misplaced, 5, "database-1")).isCloseTo(64 + 5, TINY);
	}

	@Test
	void withoutShardingNobodyKnowsWhichDatabaseHasARecord() {
		Problem usual = problem(Map.of(), null, List.of(), READS, WRITES);
		Result lost = run(design("users>app-server-1", "app-server-1>database-1", "app-server-1>database-2"), usual);
		assertThat(lost.timeline().get(5).old()).isCloseTo(40, TINY);
		assertThat(lost.timeline().get(5).good()).as("the other reads, and every write").isCloseTo(40 + 10, TINY);
		assertThat(sum(run(sharded("sharding-1", 2), usual), Second::old)).isZero();
	}

	@Test
	void aSlowShardHoldsUpTheServerThroughSharding() {
		Failure slow = new Failure(Effect.SLOW, "database", 5, 25, 200, "database-1");
		Result result = run(sharded("sharding-1", 2), problem(Map.of(), null, List.of(slow), READS));
		assertThat(at(result, 4, "app-server-1").capacity()).isEqualTo(100);
		assertThat(at(result, 8, "app-server-1").capacity()).isLessThan(50);
	}

	// Records that move

	@Test
	void recordsAreCopiedWhileTheOldDatabaseKeepsAnswering() {
		Result result = run(sharded("checked-switch-1", 2), problem(Map.of(), MOVE, List.of(), READS, WRITES));
		assertThat(received(result, 2, "database-1")).isCloseTo(90, TINY);
		assertThat(received(result, 2, "database-2")).isZero();
		assertThat(at(result, 2, "database-1").capacity()).as("making copies is work").isEqualTo(900);
		assertThat(shard(result, 2, "database-2").inUse()).isFalse();
		// Half of 1,000 records move. After three seconds 300 are copied, and 5 of them changed again each second.
		assertThat(shard(result, 2, "database-2").copied()).isCloseTo(1 - (500 - 300 + 15) / 500.0, TINY);
	}

	@Test
	void aCheckedSwitchHappensWhenNothingIsMissingAndCostsOneShortWait() {
		Result result = run(sharded("checked-switch-1", 2), problem(Map.of(), MOVE, List.of(), READS, WRITES));
		// 100 copied and 5 changed each second: 500 are done in the sixth.
		assertThat(shard(result, 4, "database-2").inUse()).isFalse();
		assertThat(shard(result, 5, "database-2")).isEqualTo(new Shard(2, 2, 0, 1, true));
		assertThat(result.timeline().get(5).late()).as("requests for records that moved").isCloseTo(45, TINY);
		assertThat(result.timeline().get(6).good()).isCloseTo(90, TINY);
		assertThat(received(result, 6, "database-1")).isCloseTo(45, TINY);
		assertThat(at(result, 6, "database-1").capacity()).isEqualTo(1000);
		assertThat(sum(result, Second::old)).as("nothing is lost").isZero();
	}

	@Test
	void anEarlySwitchLeavesRecordsBehindForGood() {
		Result result = run(sharded("early-switch-1", 2), problem(Map.of(), MOVE, List.of(), READS, WRITES));
		double missing = (500 - 300 + 15) / 500.0;
		assertThat(result.timeline().get(2).old()).isZero();
		for (int second : new int[] { 3, 10, 29 }) {
			assertThat(shard(result, second, "database-2").copied()).isCloseTo(1 - missing, TINY);
			assertThat(result.timeline().get(second).old()).isCloseTo(40 * missing, TINY);
		}
	}

	@Test
	void aSwitchTooLateToMatterIsNotEarly() {
		Move patient = new Move(MOVE.from(), MOVE.records(), MOVE.copyPerSecond(), 20, MOVE.pauseMs());
		Result result = run(sharded("early-switch-1", 2), problem(Map.of(), patient, List.of(), READS));
		assertThat(sum(result, Second::old)).isZero();
	}

	@Test
	void aNewDatabaseThatIsDownCopiesNothingSoTheSwitchWaits() {
		Failure down = new Failure(Effect.KILL, "database", 2, 12, 1, "database-2");
		Result result = run(sharded("checked-switch-1", 2), problem(Map.of(), MOVE, List.of(down), READS));
		assertThat(shard(result, 11, "database-2").inUse()).isFalse();
		assertThat(sum(result, s -> s.old() + s.failed())).isZero();
		assertThat(shard(result, 15, "database-2").inUse()).isTrue();
	}

	@Test
	void withNowhereToMoveNothingHappens() {
		Result result = run(sharded("early-switch-1", 1), problem(Map.of(), MOVE, List.of(), READS, WRITES));
		assertThat(result.overall().goodShare()).isEqualTo(1);
		assertThat(at(result, 1, "database-1").capacity()).isEqualTo(1000);
	}

	// Rules that hold for all of it

	@Test
	void everyRequestIsCountedOnceAndTheBuildOrderDoesNotMatter() {
		Map<Kind, Popular> popular = Map.of(Kind.READ, new Popular(0.7, 3, 4));
		Failure slow = new Failure(Effect.SLOW, "database", 12, 20, 30);
		Flow many = new Flow(Kind.READ, 60, 10, 20);
		for (String sharder : List.of("sharding-1", "data-service-1", "early-switch-1", "checked-switch-1")) {
			for (String cache : List.of("cache-1", "lease-cache-1")) {
				Design design = sharded(sharder, 3, "app-server-1>" + cache);
				Problem problem = problem(popular, MOVE, List.of(slow), READS, WRITES, many);
				Result result = run(design, problem);
				assertThat(sum(result, s -> s.good() + s.late() + s.old() + s.failed())).as(sharder + " " + cache)
					.isPositive()
					.isLessThanOrEqualTo(sum(result, s -> s.newRequests() + s.retries()) + 1e-6);
				List<Node> nodes = new ArrayList<>(design.nodes());
				List<Link> links = new ArrayList<>(design.links());
				Collections.shuffle(nodes, new Random(3));
				Collections.shuffle(links, new Random(4));
				assertThat(run(new Design(nodes, links), problem)).isEqualTo(result).isEqualTo(run(design, problem));
			}
		}
	}

	@Test
	void onlyOneComponentDecidesWhereRecordsAreAndNothingGoesAroundIt() {
		Problem problem = problem(Map.of(), MOVE, List.of(), READS, WRITES);
		assertThat(codes(sharded("sharding-1", 2), problem)).isEmpty();
		assertThat(codes(sharded("sharding-1", 2, "app-server-1>early-switch-1", "early-switch-1>database-1"), problem))
			.containsExactly("too_many");
		assertThat(codes(sharded("sharding-1", 2, "app-server-1>database-2"), problem)).containsExactly("skips_sharding");
		assertThat(codes(design("users>app-server-1", "app-server-1>sharding-1", "sharding-1>database-2"), problem))
			.containsExactly("records_gone");
		assertThat(codes(design("users>app-server-1", "app-server-1>sharding-1"), problem)).containsExactly("not_connected");
	}

	private static List<String> codes(Design design, Problem problem) {
		return DesignCheck.all(design, problem, COMPONENTS).stream().map(Issue::code).toList();
	}
}
