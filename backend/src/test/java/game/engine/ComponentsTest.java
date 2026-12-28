package game.engine;

import static game.engine.Fixtures.*;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.within;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;

import org.assertj.core.data.Offset;
import org.junit.jupiter.api.Test;

import game.engine.Problem.Effect;
import game.engine.Problem.Failure;
import game.engine.Problem.Flow;
import game.engine.Problem.Kind;
import game.engine.Problem.Popular;
import game.engine.Result.ComponentSecond;
import game.engine.Result.Second;
import game.engine.Result.State;

/** How the cache, CDN, object storage, read replica, queue and worker behave, well and badly. */
class ComponentsTest {

	private static final Offset<Double> CLOSE = within(0.01);

	private static final Design CACHED = design("users>app-server", "app-server>cache", "app-server>database");

	private static final Design REPLICATED = design("users>app-server", "app-server>database", "app-server>read-replica",
			"database>read-replica");

	private static final Design QUEUED = design("users>app-server", "app-server>database", "app-server>queue",
			"queue>worker");

	private static Flow all(Kind kind, double perSecond) {
		return new Flow(kind, perSecond, 0, 30);
	}

	private static Failure kill(String type, int from, int to) {
		return new Failure(Effect.KILL, type, from, to, 1);
	}

	private static Problem reads(double share, int items, Failure... failures) {
		return problem(Map.of(Kind.READ, new Popular(share, items)), 1, List.of(failures), all(Kind.READ, 80));
	}

	private static Problem files(double share, int items, Failure... failures) {
		return problem(Map.of(Kind.STATIC, new Popular(share, items)), 1, List.of(failures), all(Kind.STATIC, 40),
				all(Kind.READ, 10));
	}

	private static Result run(Design design, Problem problem) {
		return ENGINE.run(design, problem, 1);
	}

	// Cache

	@Test
	void aCacheStartsEmptyAndTakesOverRepeatedReadsAsItWarmsUp() {
		Result result = run(CACHED, reads(1, 80));
		assertThat(at(result, 0, "cache").hitShare()).isZero();
		assertThat(at(result, 0, "database").received()).isEqualTo(80, CLOSE);
		// 80 random picks out of 80 items find 1 - 1/e of them.
		assertThat(at(result, 1, "cache").hitShare()).isEqualTo(0.632, within(0.001));
		assertThat(at(result, 1, "database").received()).isEqualTo(80 * 0.368, within(0.1));
		assertThat(at(result, 20, "database").received()).isLessThan(0.1);
		assertThat(result.timeline()).allMatch(second -> Math.abs(second.good() - 80) < 0.01);
	}

	@Test
	void aRestartedCacheIsEmptyAndTheDatabaseTakesEverythingUntilItWarmsUp() {
		Result result = run(CACHED, reads(1, 80, kill("cache", 20, 21)));
		assertThat(at(result, 19, "database").received()).isLessThan(0.1);
		assertThat(at(result, 20, "cache").state()).isEqualTo(State.DOWN);
		assertThat(at(result, 20, "database").received()).isEqualTo(80, CLOSE);
		assertThat(at(result, 21, "cache").hitShare()).isZero();
		assertThat(at(result, 21, "database").received()).isEqualTo(80, CLOSE);
		assertThat(at(result, 22, "database").received()).isBetween(20.0, 40.0);
		// Losing a cache is not an error by itself. Here the database can carry the load.
		assertThat(result.timeline()).allMatch(second -> second.failed() == 0);
	}

	@Test
	void aCacheDoesNotHelpWithVariedReadsOrMoreItemsThanItHolds() {
		assertThat(at(run(CACHED, reads(0, 80)), 29, "database").received()).isEqualTo(80, CLOSE);
		assertThat(at(run(CACHED, reads(0.5, 80)), 29, "database").received()).isEqualTo(40, within(0.1));
		// It holds 1000 of 4000 items.
		Problem busy = problem(Map.of(Kind.READ, new Popular(1, 4000)), 1, List.of(), all(Kind.READ, 90));
		assertThat(run(CACHED, busy).timeline()).allMatch(second -> second.components()
			.stream()
			.noneMatch(c -> c.hitShare() != null && c.hitShare() > 0.25));
	}

	@Test
	void aCacheThatCannotKeepUpPassesTheRestOnInsteadOfFailing() {
		// 20 times slower leaves room for 50 lookups a second.
		Result result = run(CACHED, reads(1, 80, new Failure(Effect.SLOW, "cache", 20, 25, 20)));
		assertThat(at(result, 20, "cache").state()).isEqualTo(State.STRUGGLING);
		assertThat(at(result, 20, "database").received()).isEqualTo(30, within(0.1));
		assertThat(result.timeline().get(20).failed()).isZero();
		// Waiting for slow lookups then holds up the server.
		assertThat(at(result, 21, "app-server").capacity()).isLessThan(60);
	}

	@Test
	void writesSkipTheCache() {
		Problem mixed = problem(Map.of(Kind.READ, new Popular(1, 80)), 1, List.of(), all(Kind.READ, 70), all(Kind.WRITE, 10));
		assertThat(at(run(CACHED, mixed), 29, "cache").received()).isEqualTo(70, CLOSE);
		assertThat(at(run(CACHED, mixed), 29, "database").received()).isEqualTo(10, within(0.1));
	}

	// CDN and object storage

	@Test
	void filesAreLateFromFarAwayAndOnTimeFromACdn() {
		Result far = run(oneServer(), files(1, 40));
		assertThat(far.timeline().get(20).late()).isEqualTo(40, CLOSE);
		assertThat(far.timeline().get(20).good()).isEqualTo(10, CLOSE);

		Result near = run(design("users>cdn", "cdn>app-server", "app-server>database"), files(1, 40));
		assertThat(near.timeline().get(0).late()).isEqualTo(40, CLOSE);
		assertThat(at(near, 1, "cdn").hitShare()).isEqualTo(0.632, within(0.001));
		assertThat(near.timeline().get(20).good()).isEqualTo(50, within(0.1));
	}

	@Test
	void whatTheCdnMissesTravelsTheWholeWayAndIsWorkForTheServer() {
		Result result = run(design("users>cdn", "cdn>app-server", "app-server>database"), files(0.5, 40));
		assertThat(result.timeline().get(29).late()).isEqualTo(20, within(0.1));
		// 20 files at 2 requests' worth of work each, and 10 reads.
		assertThat(at(result, 29, "app-server").received()).isEqualTo(50, within(0.1));
	}

	@Test
	void objectStorageTakesMissesOffTheServerButIsNoCloser() {
		Result result = run(design("users>cdn", "cdn>app-server", "cdn>object-storage", "app-server>database"),
				files(0.5, 40));
		assertThat(at(result, 29, "object-storage").received()).isEqualTo(20, within(0.1));
		assertThat(at(result, 29, "object-storage").delayMs()).isGreaterThan(50);
		assertThat(at(result, 29, "app-server").received()).isEqualTo(10, CLOSE);
		assertThat(result.timeline().get(29).late()).isEqualTo(20, within(0.1));

		// Without a CDN the server only passes files on, which is less work than reading them itself.
		Result noCdn = run(design("users>app-server", "app-server>database", "app-server>object-storage"), files(1, 40));
		assertThat(at(noCdn, 29, "app-server").received()).isEqualTo(50, CLOSE);
		assertThat(noCdn.timeline().get(29).late()).isEqualTo(40, CLOSE);
	}

	@Test
	void overloadedObjectStorageMakesFilesWaitAndThenFail() {
		// 50 times slower serves 10 of the 40 files a second.
		Result result = run(design("users>app-server", "app-server>database", "app-server>object-storage"),
				files(1, 40, new Failure(Effect.SLOW, "object-storage", 5, 25, 50)));
		assertThat(at(result, 5, "object-storage").waiting()).isEqualTo(20, CLOSE);
		assertThat(at(result, 5, "object-storage").errors()).isEqualTo(10, CLOSE);
		// The server is stuck waiting for files, so it cannot answer the reads either.
		assertThat(at(result, 6, "app-server").capacity()).isLessThan(10);
		assertThat(result.timeline().get(6).good()).isLessThan(1);
	}

	@Test
	void aCdnThatGoesDownFailsEveryoneAndComesBackEmpty() {
		Result result = run(design("users>cdn", "cdn>app-server", "app-server>database"), files(1, 40, kill("cdn", 20, 22)));
		assertThat(result.timeline().get(20).good()).isZero();
		assertThat(result.timeline().get(20).failed()).isEqualTo(50, within(0.1));
		assertThat(at(result, 22, "cdn").hitShare()).isZero();
	}

	// Read replica

	@Test
	void aReplicaTakesTheReadsAndTheDatabaseKeepsTheWrites() {
		Problem problem = problem(Map.of(), 10, List.of(), all(Kind.READ, 60), all(Kind.WRITE, 15));
		Result result = run(REPLICATED, problem);
		// 10 queries behind every read.
		assertThat(at(result, 5, "read-replica").received()).isEqualTo(600, CLOSE);
		assertThat(at(result, 5, "database").received()).isEqualTo(15, CLOSE);
		// Copying the writes takes some of its capacity.
		assertThat(at(result, 5, "read-replica").capacity()).isEqualTo(985, CLOSE);
		assertThat(at(result, 5, "read-replica").behindSeconds()).isZero();
		assertThat(result.timeline().get(5).good()).isEqualTo(75, CLOSE);
	}

	@Test
	void aReplicaFallsBehindUnderHeavyWritesShowsOldDataAndThenCatchesUp() {
		// 30 writes a second for 10 seconds, and it can copy 20.
		Result result = run(REPLICATED, problem(Map.of(), 1, List.of(), all(Kind.READ, 40), new Flow(Kind.WRITE, 30, 0, 10)));
		assertThat(at(result, 3, "read-replica").behindSeconds()).isEqualTo(2, CLOSE);
		assertThat(result.timeline().get(3).old()).isZero();
		assertThat(at(result, 9, "read-replica").behindSeconds()).isEqualTo(5, CLOSE);
		assertThat(result.timeline().get(9).old()).isEqualTo(40, CLOSE);
		assertThat(result.timeline().get(9).good()).isEqualTo(30, CLOSE);
		assertThat(result.timeline().get(15).old()).isZero();
		assertThat(result.timeline().get(15).good()).isEqualTo(40, CLOSE);
	}

	@Test
	void aSecondDatabaseIsNotAReplica() {
		// Each gets half of everything, writes too, and nothing is copied between them.
		Result result = run(design("users>app-server", "app-server>database1", "app-server>database2"),
				problem(Map.of(), 1, List.of(), all(Kind.READ, 40), all(Kind.WRITE, 20)));
		assertThat(at(result, 5, "database1").received()).isEqualTo(30, CLOSE);
		assertThat(at(result, 5, "database2").received()).isEqualTo(30, CLOSE);
	}

	@Test
	void whenAReplicaDiesReadsGoToTheOthersAndThenToTheDatabase() {
		Result one = run(REPLICATED, steady(80, kill("read-replica", 10, 20)));
		assertThat(at(one, 9, "database").received()).isZero();
		assertThat(at(one, 10, "database").received()).isEqualTo(80, CLOSE);
		assertThat(one.timeline().get(10).failed()).isZero();

		Result two = run(design("users>app-server", "app-server>database", "app-server>read-replica1",
				"app-server>read-replica2", "database>read-replica1", "database>read-replica2"),
				steady(80, kill("read-replica", 10, 20)));
		assertThat(at(two, 9, "read-replica1").received()).isEqualTo(40, CLOSE);
		assertThat(at(two, 10, "read-replica1").received() + at(two, 10, "read-replica2").received()).isEqualTo(80, CLOSE);
		assertThat(at(two, 10, "database").received()).isZero();
	}

	@Test
	void anOverloadedReplicaFailsReads() {
		Result result = run(REPLICATED, problem(Map.of(), 20, List.of(), all(Kind.READ, 80)));
		assertThat(at(result, 0, "read-replica").state()).isEqualTo(State.STRUGGLING);
		assertThat(at(result, 1, "read-replica").waiting()).isEqualTo(1200, CLOSE);
		// Slow answers use up the server's slots, so requests start to fail there.
		assertThat(at(result, 3, "app-server").capacity()).isLessThan(20);
		assertThat(result.timeline().get(3).failed()).isGreaterThan(50);
	}

	/** Reading costs it twice as much, but several of them share writes too. */
	@Test
	void aDatabaseThatWorksMoreForReadsIsFullSoonerButNotSlowerForItsQueries() {
		Component nosql = new Component("nosql-database", Role.DATABASE, 80, 1000, 5, 0, 0, 0, 0, Map.of(Kind.READ, 2.0), 0, false, false, false,
				List.of());
		Component server = new Component("app-server", Role.SERVER, 40, 100, 10, 20, 0, 0, 0, Map.of(), 0, false, false, false,
				List.of("nosql-database"));
		Engine engine = new Engine(new Components(List.of("app-server"), List.of(server, nosql)), BALANCE);
		Problem base = problem(Map.of(), 1, List.of(), all(Kind.READ, 40), all(Kind.WRITE, 20));
		Problem problem = base.offering(List.of("app-server", "nosql-database"));
		Result one = engine.run(design("users>app-server", "app-server>nosql-database"), problem, 1);
		assertThat(at(one, 5, "nosql-database").received()).isEqualTo(100, CLOSE);
		Result two = engine.run(design("users>app-server", "app-server>nosql-database1", "app-server>nosql-database2"), problem, 1);
		assertThat(at(two, 5, "nosql-database1").received()).isEqualTo(50, CLOSE);
	}

	// Queue and worker

	@Test
	void aQueueTakesSlowTasksOffTheServer() {
		Problem problem = problem(Map.of(), 1, List.of(), all(Kind.READ, 60), all(Kind.TASK, 5));
		// 5 tasks at 10 requests' worth of work each, with 60 reads, are too much for a server that handles 100.
		Result alone = run(oneServer(), problem);
		assertThat(at(alone, 10, "app").load()).isGreaterThan(1);
		assertThat(alone.timeline().get(10).good()).isZero();

		Result queued = run(QUEUED, problem);
		assertThat(at(queued, 10, "app-server").received()).isEqualTo(65, CLOSE);
		assertThat(queued.timeline().get(10).good()).isEqualTo(65, CLOSE);
		assertThat(at(queued, 10, "worker").received()).isEqualTo(5, CLOSE);
		assertThat(at(queued, 10, "queue").waiting()).isZero();
	}

	@Test
	void tooFewWorkersLetTheQueueGrowUntilItDropsTasks() {
		// 20 tasks a second arrive, one worker does 5, and the queue has room for 100.
		Result result = run(QUEUED, problem(Map.of(), 1, List.of(), all(Kind.TASK, 20)));
		assertThat(at(result, 0, "queue").waiting()).isEqualTo(15, CLOSE);
		assertThat(at(result, 4, "queue").waiting()).isEqualTo(75, CLOSE);
		assertThat(result.timeline().get(4).failed()).isZero();
		assertThat(at(result, 10, "queue").waiting()).isEqualTo(95, CLOSE);
		assertThat(at(result, 10, "queue").state()).isEqualTo(State.STRUGGLING);
		assertThat(at(result, 10, "queue").errors()).isGreaterThan(15);
		assertThat(result.timeline().get(10).good()).isEqualTo(5, CLOSE);

		// Four workers keep up.
		Result enough = run(design("users>app-server", "app-server>database", "app-server>queue", "queue>worker1",
				"queue>worker2", "queue>worker3", "queue>worker4"), problem(Map.of(), 1, List.of(), all(Kind.TASK, 20)));
		assertThat(enough.timeline()).allMatch(second -> second.failed() == 0);
		assertThat(at(enough, 29, "queue").waiting()).isZero();
	}

	@Test
	void aQueueKeepsTasksWhileTheWorkerIsDownAndTheWorkerCatchesUp() {
		Result result = run(QUEUED, problem(Map.of(), 1, List.of(kill("worker", 5, 10)), all(Kind.TASK, 4)));
		assertThat(at(result, 9, "queue").waiting()).isEqualTo(20, CLOSE);
		assertThat(at(result, 9, "worker").state()).isEqualTo(State.DOWN);
		assertThat(at(result, 14, "queue").waiting()).isEqualTo(15, CLOSE);
		assertThat(result.timeline()).allMatch(second -> second.failed() == 0);
	}

	@Test
	void aQueueThatIsDownRefusesTasks() {
		Result result = run(QUEUED, problem(Map.of(), 1, List.of(kill("queue", 5, 10)), all(Kind.TASK, 4)));
		assertThat(result.timeline().get(5).failed()).isEqualTo(4, CLOSE);
		assertThat(at(result, 5, "worker").received()).isZero();
	}

	// All of them together

	private static final List<String> EVERYTHING = List.of("users>cdn", "cdn>load-balancer", "cdn>object-storage",
			"load-balancer>app-server1", "load-balancer>app-server2", "app-server1>cache", "app-server2>cache",
			"app-server1>database", "app-server2>database", "app-server1>read-replica", "app-server2>read-replica",
			"database>read-replica", "app-server1>queue", "app-server2>queue", "queue>worker");

	private static final Problem MIXED = problem(
			Map.of(Kind.READ, new Popular(0.6, 300), Kind.STATIC, new Popular(0.8, 200)), 1,
			List.of(kill("cache", 8, 10), kill("app-server", 12, 18),
					new Failure(Effect.SLOW, "read-replica", 20, 26, 40)),
			all(Kind.READ, 80), all(Kind.WRITE, 15), all(Kind.STATIC, 60), all(Kind.TASK, 7));

	@Test
	void noRequestIsLostOrInventedInABigDesign() {
		double waitingBefore = 0;
		for (Second second : run(design(EVERYTHING.toArray(String[]::new)), MIXED).timeline()) {
			// Tasks in the queue were already counted as answered.
			double waiting = second.components()
				.stream()
				.filter(c -> !c.type().equals("queue"))
				.mapToDouble(ComponentSecond::waiting)
				.sum();
			double in = second.newRequests() + second.retries() + waitingBefore;
			double out = second.good() + second.late() + second.old() + second.failed() + waiting;
			assertThat(out).as("second " + second.second()).isEqualTo(in, within(0.001));
			waitingBefore = waiting;
		}
	}

	@Test
	void aBigDesignScoresTheSameEveryTimeAndInAnyBuildOrder() {
		Result first = run(design(EVERYTHING.toArray(String[]::new)), MIXED);
		assertThat(run(design(EVERYTHING.toArray(String[]::new)), MIXED)).isEqualTo(first);

		List<String> backwards = new ArrayList<>(EVERYTHING);
		Collections.reverse(backwards);
		assertThat(run(design(backwards.toArray(String[]::new)), MIXED).score()).isEqualTo(first.score());
	}
}
