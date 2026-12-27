package game.engine;

import static game.engine.Fixtures.ENGINE;
import static game.engine.Fixtures.at;
import static game.engine.Fixtures.design;
import static game.engine.Fixtures.waiting;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.offset;

import java.util.List;
import java.util.function.ToDoubleFunction;

import org.junit.jupiter.api.Test;

import game.engine.InvalidDesignException.Issue;
import game.engine.Problem.Flow;
import game.engine.Problem.Kind;
import game.engine.Result.Second;
import game.engine.Result.State;

/**
 * Work that waits for its turn and may wait too long. A worker does 5 tasks a second, the queue holds 100 and the stream
 * 1,000. A write is 25 queries, so the database can take 40 a second. A room lets in 20.
 */
class WaitingTest {

	private static final Design QUEUED = design("users>app-server", "app-server>queue", "queue>worker-1");

	private static final Design QUEUED_TWO = design("users>app-server", "app-server>queue", "queue>worker-1",
			"queue>worker-2");

	private static final Design STREAMED_TWO = design("users>app-server", "app-server>event-stream",
			"event-stream>worker-1", "event-stream>worker-2");

	private static final Design ONE_ROOM = room("waiting-room");

	private static final Design ONE_FAIR = room("fair-queue");

	private static final Design TWO_ROOMS = design("users>load-balancer", "load-balancer>waiting-room-1",
			"load-balancer>waiting-room-2", "waiting-room-1>app-server", "waiting-room-2>app-server", "app-server>database");

	/** 60 orders a second for 8 seconds, then 5 a second. */
	private static final Flow[] DROP = { new Flow(Kind.WRITE, 60, 0, 8), new Flow(Kind.WRITE, 5, 8, 30) };

	private static Design room(String type) {
		return design("users>" + type, type + ">app-server", "app-server>database");
	}

	private static Flow tasks(double perSecond, int from, int to) {
		return new Flow(Kind.TASK, perSecond, from, to);
	}

	private static double sum(Result result, ToDoubleFunction<Second> what) {
		return result.timeline().stream().mapToDouble(what).sum();
	}

	@Test
	void aQueueAddsNoWorkingPowerOnlyWorkersDo() {
		Problem problem = waiting(6, 0, tasks(9, 0, 30));
		Result one = ENGINE.run(QUEUED, problem, 1);
		Result two = ENGINE.run(QUEUED_TWO, problem, 1);

		// One worker starts 5 a second however long the line is, and the rest is lost.
		assertThat(sum(one, Second::good)).isCloseTo(5 * 30, offset(1e-6));
		assertThat(sum(one, Second::failed)).isCloseTo(4 * 30, offset(1e-6));
		assertThat(at(one, 5, "queue").waiting()).isGreaterThan(at(one, 2, "queue").waiting());
		assertThat(two.overall().goodShare()).isEqualTo(1);
		assertThat(two.overall().longestWaitSeconds()).isZero();
	}

	@Test
	void aTaskThatWaitsTooLongIsLostAndDoesNotComeBack() {
		Result result = ENGINE.run(QUEUED, waiting(3, 0, tasks(30, 0, 2)), 1);
		// 5 are started in each of seconds 0 to 3. Those from second 0 leave after second 3, and the others after second 4.
		assertThat(at(result, 3, "queue").line().gaveUp()).isCloseTo(10, offset(1e-9));
		assertThat(at(result, 4, "queue").line().gaveUp()).isCloseTo(25, offset(1e-9));
		assertThat(sum(result, Second::good)).isCloseTo(25, offset(1e-9));
		assertThat(sum(result, Second::retries)).isZero();
	}

	@Test
	void aStreamKeepsABurstThatAQueueDropsButDoesNotDrainFaster() {
		Problem burst = waiting(25, 0, tasks(50, 0, 4));
		Result queue = ENGINE.run(QUEUED_TWO, burst, 1);
		Result stream = ENGINE.run(STREAMED_TWO, burst, 1);

		assertThat(at(queue, 3, "queue").errors()).isPositive();
		assertThat(sum(queue, Second::failed)).isGreaterThan(50);
		assertThat(sum(stream, Second::failed)).isZero();
		assertThat(sum(stream, Second::good)).isCloseTo(200, offset(1e-6));
		assertThat(at(stream, 10, "event-stream").line().letIn()).isEqualTo(at(queue, 10, "queue").line().letIn()).isEqualTo(10);
		// Too few workers for the time there is, and even the stream loses work.
		assertThat(sum(ENGINE.run(STREAMED_TWO, waiting(10, 0, tasks(50, 0, 4)), 1), Second::failed)).isGreaterThan(50);
	}

	@Test
	void aStreamHasLimitsToo() {
		Result result = ENGINE.run(STREAMED_TWO, waiting(25, 0, tasks(90, 0, 14)), 1);
		assertThat(at(result, 13, "event-stream").errors()).isPositive();
		assertThat(at(result, 13, "event-stream").waiting()).isLessThanOrEqualTo(1000);
	}

	@Test
	void lettingOrdersInSlowlyKeepsTheDatabaseHealthy() {
		Problem drop = waiting(25, 0, DROP);
		Design open = design("users>load-balancer", "load-balancer>app-server-1", "load-balancer>app-server-2",
				"load-balancer>app-server-3", "app-server-1>database", "app-server-2>database", "app-server-3>database");
		Result none = ENGINE.run(open, drop, 1);
		Result room = ENGINE.run(ONE_ROOM, drop, 1);

		assertThat(at(none, 5, "database").state()).isEqualTo(State.STRUGGLING);
		assertThat(none.overall().goodShare()).isLessThan(0.6);
		assertThat(at(room, 5, "database").load()).isEqualTo(0.5);
		assertThat(at(room, 5, "waiting-room").line().letIn()).isEqualTo(20);
		assertThat(at(room, 5, "waiting-room").waiting()).isCloseTo(240, offset(1e-9));
		// It is a lottery, so a few of the first are unlucky for too long.
		assertThat(room.overall().goodShare()).isBetween(0.99, 1.0);
		assertThat(ENGINE.run(ONE_FAIR, drop, 1).overall().goodShare()).isEqualTo(1);
	}

	@Test
	void tooManyRoomsPushTooHardAgain() {
		Design three = design("users>load-balancer", "load-balancer>waiting-room-1", "load-balancer>waiting-room-2",
				"load-balancer>waiting-room-3", "waiting-room-1>app-server", "waiting-room-2>app-server",
				"waiting-room-3>app-server", "app-server>database");
		Flow[] steady = { new Flow(Kind.WRITE, 60, 0, 20) };
		Result tooMany = ENGINE.run(three, waiting(25, 0, steady), 1);
		assertThat(tooMany.overall().goodShare()).isLessThan(0.3);
		assertThat(tooMany.timeline()).anyMatch(second -> second.components().getLast().state() == State.STRUGGLING);
		assertThat(ENGINE.run(TWO_ROOMS, waiting(25, 0, steady), 1).overall().goodShare()).isGreaterThan(0.95);
	}

	/** Orders that never got in are lost, so keeping everyone outside is no way to score. */
	@Test
	void lettingAlmostNobodyInScoresBadly() {
		Result result = ENGINE.run(ONE_ROOM, waiting(5, 0, new Flow(Kind.WRITE, 70, 0, 30)), 1);
		assertThat(at(result, 20, "database").state()).isEqualTo(State.IDLE);
		assertThat(result.overall().goodShare()).isLessThan(0.35);
		assertThat(result.score().goalPoints()).isZero();
		assertThat(result.score().total()).isLessThan(50);
	}

	@Test
	void whoeverStillWaitsWhenTheTestEndsIsLost() {
		Result result = ENGINE.run(ONE_ROOM, waiting(25, 0, new Flow(Kind.WRITE, 50, 20, 30)), 1);
		assertThat(at(result, 28, "waiting-room").line().gaveUp()).isZero();
		assertThat(at(result, 29, "waiting-room").line().gaveUp()).isCloseTo(300, offset(1e-9));
		assertThat(result.timeline().getLast().failed()).isCloseTo(300, offset(1e-9));
	}

	@Test
	void readsWalkPastTheLine() {
		Result result = ENGINE.run(ONE_ROOM, waiting(25, 0, new Flow(Kind.WRITE, 60, 0, 5), new Flow(Kind.READ, 30, 0, 30)), 1);
		assertThat(result.timeline().get(3).good()).isCloseTo(50, offset(1e-9));
		assertThat(at(result, 3, "app-server").received()).isCloseTo(50, offset(1e-9));
	}

	@Test
	void aFairQueueServesAsManyAsARandomOneButInTurn() {
		Problem drop = waiting(25, 3, DROP);
		Result random = ENGINE.run(ONE_ROOM, drop, 1);
		Result fair = ENGINE.run(ONE_FAIR, drop, 1);

		for (int second = 0; second < 20; second++) {
			assertThat(at(fair, second, "fair-queue").line().letIn()).isEqualTo(20, offset(1e-9));
			assertThat(at(random, second, "waiting-room").line().letIn()).isEqualTo(20, offset(1e-9));
		}
		assertThat(fair.timeline()).allMatch(second -> second.unfair() == 0);
		assertThat(fair.overall().goodShare()).isEqualTo(1);
		assertThat(sum(random, Second::unfair)).isGreaterThan(100);
		assertThat(random.overall().goodShare()).isLessThan(0.8);
		// Some of the first group are still outside long after a fair queue has let all of them in.
		assertThat(at(random, 15, "waiting-room").line().longestSeconds()).isEqualTo(15);
		assertThat(at(fair, 15, "fair-queue").line().longestSeconds()).isLessThan(12);
	}

	@Test
	void theOrderOnlyCountsWhereTheProblemSaysSo() {
		Result result = ENGINE.run(ONE_ROOM, waiting(25, 0, DROP), 1);
		assertThat(result.timeline()).allMatch(second -> second.unfair() == 0);
		assertThat(result.overall().goodShare()).isGreaterThan(0.99);
	}

	@Test
	void aLineTakesFromTheOldestGroupOrFromEveryGroupAlike() {
		for (boolean inOrder : new boolean[] { true, false }) {
			WaitingLine line = new WaitingLine();
			line.join(1, 30);
			line.join(2, 10);
			assertThat(line.take(20, inOrder)).isEqualTo(inOrder ? List.of(new WaitingLine.Group(1, 20))
					: List.of(new WaitingLine.Group(1, 15), new WaitingLine.Group(2, 5)));
			assertThat(line.total()).isEqualTo(20);
			assertThat(line.oldest(9)).isEqualTo(1);
			assertThat(line.leave(1)).isEqualTo(inOrder ? 10 : 15);
			assertThat(line.take(100, inOrder)).hasSize(1);
			assertThat(line.oldest(9)).isEqualTo(9);
		}
	}

	@Test
	void nothingIsLostOrInventedAndEveryRunIsTheSame() {
		Design everything = design("users>rate-limiter", "rate-limiter>load-balancer", "load-balancer>waiting-room",
				"load-balancer>fair-queue", "waiting-room>app-server", "fair-queue>app-server", "app-server>database",
				"app-server>event-stream", "event-stream>worker-1");
		// It ends early, so that no component still has requests in its own line at the end.
		Problem p = waiting(6, 1, new Flow(Kind.READ, 40, 0, 22, 20), new Flow(Kind.READ, 200, 4, 20, 1),
				new Flow(Kind.WRITE, 70, 2, 16), tasks(9, 0, 22));
		Problem moving = new Problem(p.seconds(), p.flows(), 0.1, p.popular(), 1, 15, 0, 0, 6, 1, p.failures(), 300, 0.95, 400,
				200, p.offered(), p.limits(), p.move(), false);
		Result result = ENGINE.run(everything, moving, 7);
		assertThat(sum(result, s -> s.good() + s.late() + s.old() + s.unfair() + s.failed() + s.limited()))
			.isCloseTo(sum(result, s -> s.newRequests() + s.retries()), offset(1e-6));
		assertThat(sum(result, Second::limited)).isPositive();
		assertThat(sum(result, Second::unfair)).isPositive();
		assertThat(sum(result, Second::failed)).isPositive();
		assertThat(ENGINE.run(everything, moving, 7)).isEqualTo(result);
	}

	@Test
	void roomsAndLimitersFollowTheConnectionRules() {
		Problem problem = waiting(5, 0, new Flow(Kind.WRITE, 1, 0, 30));
		assertThat(check(problem, "users>rate-limiter", "rate-limiter>waiting-room", "waiting-room>app-server",
				"app-server>database")).isEmpty();
		assertThat(check(problem, "users>waiting-room")).containsExactly("not_connected");
		assertThat(check(problem, "users>waiting-room", "waiting-room>database")).containsExactly("illegal_link");
		assertThat(check(problem, "users>load-balancer", "load-balancer>rate-limiter", "rate-limiter>app-server",
				"app-server>database")).containsExactly("illegal_link");
		// A balancer sends traffic to everyone behind it, so both ways have to lead somewhere.
		assertThat(check(problem, "users>load-balancer", "load-balancer>waiting-room", "load-balancer>app-server-2",
				"waiting-room>app-server-1", "app-server-1>database", "app-server-2>cache")).containsExactly("no_route");
	}

	private static List<String> check(Problem problem, String... links) {
		return DesignCheck.all(design(links), problem, Fixtures.COMPONENTS).stream().map(Issue::code).toList();
	}
}
