package game.engine;

import static game.engine.Fixtures.ENGINE;
import static game.engine.Fixtures.at;
import static game.engine.Fixtures.design;
import static game.engine.Fixtures.waiting;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.offset;

import org.junit.jupiter.api.Test;

import game.engine.Problem.Flow;
import game.engine.Problem.Kind;
import game.engine.Result.Second;

/** The server handles 100 requests a second, and the limiter lets through 10 from each caller. */
class RateLimiterTest {

	/** 50 callers who send 1 a second each. */
	private static final Flow EVERYONE = new Flow(Kind.READ, 50, 0, 30, 50);

	private static final Flow NOISY = new Flow(Kind.READ, 400, 5, 25, 1);

	private static final Design OPEN = design("users>app-server", "app-server>database");

	private static final Design LIMITED = design("users>rate-limiter", "rate-limiter>app-server", "app-server>database");

	@Test
	void oneNoisyCallerHurtsEveryoneUntilItIsLimited() {
		Problem problem = waiting(0, 0, EVERYONE, NOISY);
		Result open = ENGINE.run(OPEN, problem, 1);
		Result limited = ENGINE.run(LIMITED, problem, 1);

		assertThat(open.overall().goodShare()).isLessThan(0.5);
		assertThat(open.timeline().get(10).failed()).isGreaterThan(100);
		// All 50 ordinary requests and the 10 that the noisy caller may send.
		Second during = limited.timeline().get(10);
		assertThat(during.good()).isCloseTo(60, offset(1e-9));
		assertThat(during.failed()).isZero();
		assertThat(limited.overall().goodShare()).isEqualTo(1);
	}

	@Test
	void whatIsLimitedIsCountedApartFromFailuresAndDoesNotComeBack() {
		Second during = ENGINE.run(LIMITED, waiting(0, 0, EVERYONE, NOISY), 1).timeline().get(10);
		assertThat(during.newRequests()).isCloseTo(450, offset(1e-9));
		assertThat(during.limited()).isCloseTo(390, offset(1e-9));
		assertThat(during.retries()).isZero();
		Result.ComponentSecond limiter = during.components().getFirst();
		assertThat(limiter.received()).isCloseTo(450, offset(1e-9));
		assertThat(limiter.limited()).isCloseTo(390, offset(1e-9));
		assertThat(limiter.errors()).isZero();
	}

	@Test
	void manyCallersWhoEachSendLittleAreNeverLimited() {
		Result result = ENGINE.run(LIMITED, waiting(0, 0, new Flow(Kind.READ, 90, 0, 30, 9), new Flow(Kind.WRITE, 5, 0, 30)), 1);
		assertThat(result.timeline()).allMatch(second -> second.limited() == 0);
		assertThat(result.overall().goodShare()).isEqualTo(1);
	}

	/** A gateway is the same part with health checks, so it does not need a balancer behind it. */
	@Test
	void withHealthChecksItSendsNothingToAServerThatIsDown() {
		Component gateway = new Component("rate-limiter", Role.LIMITER, 50, 10_000, 5, 0, 3, 0, 0, java.util.Map.of(), 10, false, false, false,
				java.util.List.of("app-server"));
		Engine engine = new Engine(new Components(java.util.List.of("rate-limiter"), java.util.List.of(gateway, Fixtures.SERVER, Fixtures.DATABASE)),
				Fixtures.BALANCE);
		Design two = design("users>rate-limiter", "rate-limiter>app-server1", "rate-limiter>app-server2", "app-server1>database",
				"app-server2>database");
		Problem calm = waiting(0, 0, EVERYONE, NOISY);
		Problem problem = new Problem(calm.seconds(), calm.flows(), 0, calm.popular(), 1, 1, 0, 0, 0, 0,
				java.util.List.of(new Problem.Failure(Problem.Effect.KILL, "app-server", 10, 20, 1)), 300, 0.95, 400, 200,
				java.util.List.of("rate-limiter", "app-server", "database"), java.util.Map.of(), null, false);
		Result result = engine.run(two, problem, 1);
		assertThat(result.timeline().get(8).limited()).isCloseTo(390, offset(1e-9));
		assertThat(result.timeline().get(10).failed()).as("it has not noticed yet").isPositive();
		assertThat(result.timeline().get(16).failed()).isZero();
		assertThat(ENGINE.run(two, problem, 1).timeline().get(16).failed()).as("without them it never notices").isPositive();
	}

	@Test
	void everythingBehindItGetsAnEqualShare() {
		Design mixed = design("users>rate-limiter", "rate-limiter>load-balancer", "rate-limiter>app-server-1",
				"load-balancer>app-server-2", "app-server-1>database", "app-server-2>database");
		Result result = ENGINE.run(mixed, waiting(0, 0, EVERYONE), 1);
		assertThat(at(result, 9, "app-server-1").received()).isCloseTo(25, offset(1e-9));
		assertThat(at(result, 9, "app-server-2").received()).isCloseTo(25, offset(1e-9));
	}

	/** So a limiter is no way to hide that a system is too small. */
	@Test
	void ordinaryTrafficThatIsTooMuchStillFails() {
		Result result = ENGINE.run(LIMITED, waiting(0, 0, new Flow(Kind.READ, 300, 0, 30, 300)), 1);
		assertThat(result.timeline().get(20).limited()).isZero();
		assertThat(result.timeline().get(20).failed()).isGreaterThan(100);
		assertThat(at(result, 20, "rate-limiter").errors()).isZero();
		assertThat(at(result, 20, "app-server").errors()).isGreaterThan(100);
		assertThat(result.score().total()).isLessThan(50);
	}
}
