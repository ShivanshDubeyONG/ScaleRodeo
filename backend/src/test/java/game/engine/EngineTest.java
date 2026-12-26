package game.engine;

import static game.engine.Fixtures.*;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.within;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.stream.Stream;

import org.junit.jupiter.api.Test;

import game.engine.Design.Link;
import game.engine.Design.Node;
import game.engine.Problem.Effect;
import game.engine.Problem.Failure;
import game.engine.Problem.Flow;
import game.engine.Problem.Kind;
import game.engine.Result.ComponentSecond;
import game.engine.Result.Second;
import game.engine.Result.State;

class EngineTest {

	private static final Failure SERVER_DIES = new Failure(Effect.KILL, "app-server", 10, 20, 1);

	private static final Failure DATABASE_SLOWS = new Failure(Effect.SLOW, "database", 10, 20, 100);

	@Test
	void sameInputGivesTheSameResult() {
		Problem problem = withVariation(steady(150, SERVER_DIES));
		Result first = ENGINE.run(balanced(2), problem, 7);
		Result second = new Engine(COMPONENTS, BALANCE).run(balanced(2), problem, 7);
		assertThat(second).isEqualTo(first);
	}

	@Test
	void theSeedChangesTraffic() {
		Problem problem = withVariation(steady(150));
		assertThat(ENGINE.run(balanced(2), problem, 7).timeline())
			.isNotEqualTo(ENGINE.run(balanced(2), problem, 8).timeline());
	}

	@Test
	void buildOrderAndIdsDoNotMatter() {
		// The same system built backwards, so ids that sort first now belong to the last components.
		Design rebuilt = new Design(
				List.of(new Node("1", "database"), new Node("2", "app-server"), new Node("3", "app-server"),
						new Node("4", "load-balancer")),
				List.of(new Link("3", "1"), new Link("4", "3"), new Link("2", "1"), new Link("4", "2"),
						new Link("users", "4")));
		Problem problem = withVariation(steady(150, SERVER_DIES, DATABASE_SLOWS));

		Result original = ENGINE.run(balanced(2), problem, 7);
		Result other = ENGINE.run(rebuilt, problem, 7);

		assertThat(other.score()).isEqualTo(original.score());
		assertThat(other.overall()).isEqualTo(original.overall());
		assertThat(withoutIds(other)).isEqualTo(withoutIds(original));
	}

	@Test
	void overloadSlowsFirstAndFailsLater() {
		ComponentSecond half = at(ENGINE.run(oneServer(), steady(50), 1), 0, "app");
		assertThat(half.delayMs()).isEqualTo(20, within(0.01));
		assertThat(half.errors()).isZero();
		assertThat(half.state()).isEqualTo(State.IDLE);

		ComponentSecond nearlyFull = at(ENGINE.run(oneServer(), steady(90), 1), 29, "app");
		assertThat(nearlyFull.delayMs()).isEqualTo(100, within(0.01));
		assertThat(nearlyFull.errors()).isZero();
		assertThat(nearlyFull.state()).isEqualTo(State.BUSY);

		// 150 a second into 100: 50 more wait each second, and only 200 can wait for the 2 second timeout.
		Result overloaded = ENGINE.run(oneServer(), steady(150), 1);
		assertThat(at(overloaded, 0, "app").waiting()).isEqualTo(50, within(0.01));
		assertThat(at(overloaded, 3, "app").waiting()).isEqualTo(200, within(0.01));
		assertThat(at(overloaded, 3, "app").errors()).isZero();
		assertThat(at(overloaded, 3, "app").delayMs()).isGreaterThan(at(overloaded, 0, "app").delayMs());
		assertThat(at(overloaded, 4, "app").errors()).isEqualTo(50, within(0.01));
		assertThat(at(overloaded, 4, "app").state()).isEqualTo(State.STRUGGLING);
	}

	@Test
	void failedRequestsComeBackAsRetries() {
		List<Second> timeline = ENGINE.run(oneServer(), steady(150), 1).timeline();
		assertThat(timeline.get(4).retries()).isZero();
		assertThat(timeline.get(5).retries()).isEqualTo(25, within(0.01));
		// 150 new + 25 retries into 100, with the line already full.
		assertThat(timeline.get(5).failed()).isEqualTo(75, within(0.01));
	}

	@Test
	void twoServersSurviveLosingOneAndOneServerDoesNot() {
		Result two = ENGINE.run(balanced(2), steady(80, SERVER_DIES), 1);
		// Until the load balancer notices, half of the traffic goes to the dead server.
		assertThat(two.timeline().get(10).failed()).isEqualTo(40, within(0.01));
		assertThat(two.timeline().get(12).failed()).isGreaterThan(40);
		assertThat(two.timeline().get(13).failed()).isZero();
		assertThat(two.timeline().get(15).good()).isEqualTo(80, within(0.01));

		Result one = ENGINE.run(oneServer(), steady(80, SERVER_DIES), 1);
		assertThat(at(one, 15, "app").state()).isEqualTo(State.DOWN);
		assertThat(one.overall().failureGoodShare()).isZero();
		assertThat(two.overall().failureGoodShare()).isGreaterThan(0.8);
	}

	@Test
	void theLoadBalancerAlsoTakesTimeToNoticeAServerIsBack() {
		Result result = ENGINE.run(balanced(2), steady(80, SERVER_DIES), 1);
		List<Double> received = result.timeline()
			.subList(19, 24)
			.stream()
			.map(second -> second.components().stream().filter(c -> c.type().equals("app-server")).mapToDouble(ComponentSecond::received).min().orElseThrow())
			.toList();
		assertThat(received).containsExactly(0.0, 0.0, 0.0, 0.0, 40.0);
	}

	@Test
	void withEveryServerDownTheLoadBalancerReturnsTheErrors() {
		Design design = balanced(1);
		Result result = ENGINE.run(design, steady(80, SERVER_DIES), 1);
		assertThat(at(result, 10, "app1").errors()).isEqualTo(80, within(0.01));
		assertThat(at(result, 15, "lb").errors()).isEqualTo(result.timeline().get(15).failed(), within(0.01));
		assertThat(result.timeline().get(15).good()).isZero();
	}

	@Test
	void aSlowDatabaseBlocksTheServersAndRetriesGrow() {
		// 100 times slower: 500 ms before load, and 10 a second instead of 1000.
		Result result = ENGINE.run(oneServer(), steady(80, DATABASE_SLOWS), 1);

		assertThat(at(result, 9, "app").capacity()).isEqualTo(100, within(0.01));
		assertThat(at(result, 9, "app").errors()).isZero();

		// The server itself is healthy, but its slots are held by calls to the database.
		assertThat(at(result, 12, "app").capacity()).isLessThan(20);
		assertThat(at(result, 15, "app").state()).isEqualTo(State.STRUGGLING);
		assertThat(at(result, 15, "app").errors()).isGreaterThan(0);

		assertThat(result.timeline().get(9).retries()).isZero();
		assertThat(result.timeline().get(13).retries()).isGreaterThan(0);
		assertThat(result.timeline().get(17).retries()).isGreaterThan(result.timeline().get(13).retries());
	}

	@Test
	void everyDatabaseInADesignGetsItsShareOfTheWork() {
		Design design = new Design(
				List.of(new Node("app", "app-server"), new Node("db1", "database"), new Node("db2", "database")),
				List.of(new Link("users", "app"), new Link("app", "db1"), new Link("app", "db2")));
		Result result = ENGINE.run(design, steady(80), 1);
		assertThat(at(result, 5, "db1").received()).isEqualTo(40, within(0.01));
		assertThat(at(result, 5, "db2").received()).isEqualTo(40, within(0.01));
		assertThat(result.timeline().get(5).good()).isEqualTo(80, within(0.01));
	}

	@Test
	void noRequestIsLostOrInvented() {
		Result result = ENGINE.run(balanced(2), withVariation(steady(230, SERVER_DIES, DATABASE_SLOWS)), 3);
		double waitingBefore = 0;
		for (Second second : result.timeline()) {
			double waiting = second.components().stream().mapToDouble(ComponentSecond::waiting).sum();
			double in = second.newRequests() + second.retries() + waitingBefore;
			double out = second.good() + second.late() + second.failed() + waiting;
			assertThat(out).as("second " + second.second()).isEqualTo(in, within(0.001));
			waitingBefore = waiting;
		}
	}

	@Test
	void anOverloadedServerIsALegalDesignWithABadScore() {
		Result result = ENGINE.run(oneServer(), steady(150), 1);
		assertThat(result.score().total()).isLessThan(50);
		assertThat(result.score().stars()).isZero();
		assertThat(result.overall().goalMet()).isFalse();
		assertThat(ENGINE.run(balanced(2), steady(150), 1).score().stars()).isEqualTo(3);
	}

	@Test
	void engineAndSearchArePlainJava() throws IOException {
		for (String name : List.of("engine", "search")) {
			Path folder = Path.of("src/main/java/game", name);
			if (!Files.exists(folder)) {
				continue; // search/ arrives with match review
			}
			try (Stream<Path> files = Files.walk(folder)) {
				for (Path file : files.filter(path -> path.toString().endsWith(".java")).toList()) {
					assertThat(Files.readAllLines(file).stream().filter(line -> line.startsWith("import ")))
						.as(file.toString())
						.allMatch(line -> line.startsWith("import java.util.") || line.startsWith("import game.engine.")
								|| line.startsWith("import game.search."));
				}
			}
		}
	}

	private static Problem withVariation(Problem p) {
		return new Problem(p.seconds(), List.of(p.flows().getFirst(), new Flow(Kind.WRITE, 10, 5, 25)), 0.05, p.popular(),
				p.queriesPerRead(), p.distanceMs(), p.maxLagSeconds(), p.failures(), p.delayLimitMs(), p.target(), p.budget(), p.goodCost(), p.offered(), p.limits());
	}

	private static List<String> withoutIds(Result result) {
		return result.timeline()
			.stream()
			.map(second -> second.toString().replaceAll("id=[^,]+", ""))
			.toList();
	}
}
