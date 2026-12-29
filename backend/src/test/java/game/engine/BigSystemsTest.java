package game.engine;

import static game.engine.Fixtures.at;
import static game.engine.Fixtures.design;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.within;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.function.ToDoubleFunction;
import java.util.stream.Stream;

import org.junit.jupiter.api.Test;

import game.engine.Component.Scaling;
import game.engine.Component.Signal;
import game.engine.Component.Special;
import game.engine.Problem.Effect;
import game.engine.Problem.Extras;
import game.engine.Problem.Failure;
import game.engine.Problem.Flow;
import game.engine.Problem.Kind;
import game.engine.Result.Second;
import game.engine.Result.State;

/** The parts of Arenas 5 to 7 and Solo levels 16 to 25, with small round numbers. */
class BigSystemsTest {

	private static final List<String> FRONT = List.of("load-balancer", "app-server");

	private static final Components PARTS = new Components(List.of("load-balancer", "app-server", "shedder", "router", "hurry", "spread"), List.of(
			part("load-balancer", Role.BALANCER, 10_000, 0, null, List.of("app-server", "scaler", "cpu-scaler", "clock")),
			new Component("app-server", Role.SERVER, 40, 100, 10, 20, 0, 0, 0, Map.of(), 0, false, false, false,
					List.of("database", "read-replica", "search-index", "feeds", "short-feeds", "keys", "forgetful-keys", "files", "settings")),
			new Component("database", Role.DATABASE, 90, 1000, 5, 0, 0, 0, 0, Map.of(Kind.SEARCH, 20.0), 0, false, false, false,
					List.of("read-replica", "search-index", "feeds", "short-feeds", "standby", "careful-standby", "region", "cold-region")),
			copy("search-index", Role.SEARCH_INDEX, 100, 0, null),
			copy("feeds", Role.FEED, 100, 0, new Special(null, null, null, null, null)),
			copy("short-feeds", Role.FEED, 100, 0, new Special(null, null, null, null, 1000)),
			copy("standby", Role.STANDBY, 100, 2, null),
			new Component("careful-standby", Role.STANDBY, 90, 1000, 5, 0, 2, 0, 100, Map.of(), 0, false, false, true, List.of()),
			copy("region", Role.REGION, 100, 0, null),
			copy("cold-region", Role.REGION, 100, 5, null),
			part("router", Role.ROUTER, 10_000, 1, null, List.of("load-balancer", "app-server", "region", "cold-region")),
			part("scaler", Role.SCALER, 10_000, 0, scaling(Signal.BUSY), List.of()),
			part("cpu-scaler", Role.SCALER, 10_000, 0, scaling(Signal.CPU), List.of()),
			part("clock", Role.SCALER, 10_000, 0, scaling(Signal.CLOCK), List.of()),
			part("hurry", Role.PACER, 10_000, 0, new Special(null, List.of(4, 8), null, null, null), FRONT),
			part("spread", Role.PACER, 10_000, 0, new Special(null, List.of(4, 8), true, null, null), FRONT),
			part("keys", Role.KEYS, 10_000, 0, new Special(null, null, null, null, null), List.of()),
			part("forgetful-keys", Role.KEYS, 10_000, 0, new Special(null, null, null, true, null), List.of()),
			part("shedder", Role.SHEDDER, 10_000, 0, null, FRONT),
			part("files", Role.FILES, 10_000, 0, null, List.of()),
			part("settings", Role.KEEPER, 10_000, 0, null, List.of())));

	/** Every failed request comes back a second later, as in the levels about it. */
	private static final Engine ENGINE = new Engine(PARTS, new Balance(60, 20, 20, 0.5, List.of(50, 70, 85), 0.7, 0.95, 0.95, 2000, 0.5, 0.95, null, null, null,
			null, null, null, null, new Balance.Breaker(0.5, 0.1, 2), new Balance.Scaling(0.6, 0.75, 0.3, 0.8, 2), new Balance.Shedding(0.85, 1.2),
			new Balance.Failover(0.5, 6, 4), null, null));

	private static Component part(String type, Role role, double capacity, int seconds, Special special, List<String> connectsTo) {
		return new Component(type, role, 10, capacity, 1, 0, seconds, 0, 0, Map.of(), 0, false, false, false, connectsTo, special);
	}

	/** Handles 1000 a second. */
	private static Component copy(String type, Role role, double copyPerSecond, int seconds, Special special) {
		return new Component(type, role, 70, 1000, 5, 0, seconds, 0, copyPerSecond, Map.of(), 0, false, false, false, List.of(), special);
	}

	/** Four seconds to start, and up to four servers for each one. */
	private static Special scaling(Signal signal) {
		return new Special(new Scaling(signal, 1, 4, 4), null, null, null, null);
	}

	private static Problem problem(Extras extras, List<Failure> failures, Flow... flows) {
		return new Problem(30, List.of(flows), 0, Map.of(), 1, 1, 0, 2, 0, 0, failures, 300, 0.95, 900, 400,
				PARTS.components().stream().map(Component::type).toList(), Map.of(), null, false, List.of(), extras);
	}

	private static Problem problem(List<Failure> failures, Flow... flows) {
		return problem(Extras.NONE, failures, flows);
	}

	private static Flow all(Kind kind, double perSecond) {
		return new Flow(kind, perSecond, 0, 30);
	}

	private static Failure hit(Effect effect, String type, int from, int to) {
		return new Failure(effect, type, from, to, 1);
	}

	private static Result run(Problem problem, String... links) {
		Design design = design(links);
		assertThat(DesignCheck.all(design, problem, PARTS)).isEmpty();
		Result result = ENGINE.run(design, problem, 1);
		assertThat(ENGINE.run(design, problem, 1)).as("the same every time").isEqualTo(result);
		return result;
	}

	private static double sum(Result result, int from, int to, ToDoubleFunction<Second> what) {
		return result.timeline().subList(from, to).stream().mapToDouble(what).sum();
	}

	@Test
	void retriesComeBackTogetherOrSpreadOut() {
		Problem broken = problem(List.of(hit(Effect.KILL, "database", 5, 6)), all(Kind.READ, 40));
		Result plain = run(broken, "users>app-server-1", "app-server-1>database-1");
		assertThat(plain.timeline().get(6).retries()).isEqualTo(20, within(0.01));
		Result together = run(broken, "users>hurry-1", "hurry-1>app-server-1", "app-server-1>database-1");
		assertThat(together.timeline()).filteredOn(second -> second.retries() > 0).extracting(Second::second).containsExactly(9);
		assertThat(together.timeline().get(9).retries()).isEqualTo(40, within(0.01));
		Result spread = run(broken, "users>spread-1", "spread-1>app-server-1", "app-server-1>database-1");
		assertThat(spread.timeline().subList(6, 10)).allSatisfy(second -> assertThat(second.retries()).isEqualTo(10, within(0.01)));
		assertThat(sum(spread, 10, 30, Second::retries)).isZero();
	}

	/** After the last of its tries an app gives up, so a long breakdown does not pile up for ever. */
	@Test
	void whoeverHadEveryTryGivesUp() {
		Problem broken = problem(List.of(hit(Effect.KILL, "database", 0, 30)), new Flow(Kind.READ, 40, 0, 1));
		Result result = run(broken, "users>hurry-1", "hurry-1>app-server-1", "app-server-1>database-1");
		assertThat(result.timeline()).filteredOn(second -> second.retries() > 0).extracting(Second::second).containsExactly(4, 12);
	}

	@Test
	void aLostAnswerMeansTheWriteIsDoneTwiceUnlessSomethingRemembersIt() {
		Extras lossy = new Extras(0.2, null, null, null, null);
		Problem payments = problem(lossy, List.of(), all(Kind.WRITE, 50));
		assertThat(sum(run(payments, "users>app-server-1", "app-server-1>database-1"), 0, 30, Second::twice)).isGreaterThan(200);
		Result known = run(payments, "users>app-server-1", "app-server-1>database-1", "app-server-1>keys-1");
		assertThat(sum(known, 0, 30, Second::twice)).isZero();
		assertThat(known.overall().goodShare()).isGreaterThan(0.99);
	}

	@Test
	void keysInMemoryAreGoneAfterARestart() {
		Problem payments = problem(new Extras(0.2, null, null, null, null), List.of(hit(Effect.KILL, "forgetful-keys", 10, 13)), all(Kind.WRITE, 50));
		Result result = run(payments, "users>app-server-1", "app-server-1>database-1", "app-server-1>forgetful-keys-1");
		assertThat(sum(result, 0, 10, Second::twice)).isZero();
		assertThat(sum(result, 13, 16, Second::twice)).isPositive();
		assertThat(sum(result, 20, 30, Second::twice)).isZero();
	}

	/** The server takes 100 a second. 60 of the 180 may never be turned away. */
	@Test
	void sheddingKeepsWhatIsCritical() {
		Extras rule = new Extras(null, List.of(Kind.WRITE), null, null, null);
		Problem rush = problem(rule, List.of(), all(Kind.WRITE, 60), all(Kind.READ, 120));
		Result without = run(rush, "users>app-server-1", "app-server-1>database-1");
		Result with = run(rush, "users>shedder-1", "shedder-1>app-server-1", "app-server-1>database-1");
		assertThat(sum(without, 10, 30, Second::good)).isLessThan(20 * 60);
		assertThat(with.timeline().subList(10, 30)).allSatisfy(second -> {
			assertThat(second.good()).isBetween(75.0, 100.0);
			assertThat(second.limited()).isGreaterThan(20);
		});
	}

	@Test
	void aStandbyTakesOverAndTheOldOneCatchesUp() {
		Problem broken = problem(List.of(hit(Effect.KILL, "database", 10, 20)), all(Kind.READ, 40), all(Kind.WRITE, 10));
		Result alone = run(broken, "users>app-server-1", "app-server-1>database-1");
		assertThat(sum(alone, 10, 20, Second::good)).isZero();
		Result result = run(broken, "users>app-server-1", "app-server-1>database-1", "database-1>standby-1");
		assertThat(at(result, 10, "database-1").state()).isEqualTo(State.DOWN);
		assertThat(result.timeline().get(10).good()).isZero();
		assertThat(sum(result, 15, 30, Second::failed)).isZero();
		assertThat(sum(result, 0, 30, Second::old)).isZero();
	}

	/** Nobody is down, but the two databases cannot see each other. */
	@Test
	void twoDatabasesInChargeDriftApartAndACarefulOneDoesNot() {
		Problem cut = problem(List.of(hit(Effect.CUT, "database", 8, 16)), all(Kind.READ, 40), all(Kind.WRITE, 20));
		Result quick = run(cut, "users>app-server-1", "app-server-1>database-1", "database-1>standby-1");
		assertThat(quick.timeline().get(17).components()).anyMatch(component -> component.apart() != null);
		assertThat(sum(quick, 16, 30, Second::old)).isPositive();
		Result careful = run(cut, "users>app-server-1", "app-server-1>database-1", "database-1>careful-standby-1");
		assertThat(careful.timeline()).allSatisfy(second -> {
			assertThat(second.old()).isZero();
			assertThat(second.components()).allMatch(component -> component.apart() == null);
		});
		assertThat(sum(careful, 8, 16, Second::failed)).as("it refuses writes instead").isPositive();
	}

	@Test
	void whatIsNeededTakesDownWhoNeedsItUnlessThereIsACopy() {
		Extras hidden = new Extras(null, null, Map.of("app-server", "files"), null, null);
		Problem broken = problem(hidden, List.of(hit(Effect.KILL, "files", 10, 20)), all(Kind.READ, 40));
		Result result = run(broken, "users>app-server-1", "app-server-1>database-1", "app-server-1>files-1");
		assertThat(at(result, 12, "app-server-1").state()).isEqualTo(State.DOWN);
		assertThat(at(result, 21, "app-server-1").state()).isNotEqualTo(State.DOWN);
		Result copied = run(broken, "users>app-server-1", "app-server-1>database-1", "app-server-1>files-1", "app-server-1>settings-1");
		assertThat(sum(copied, 0, 30, Second::failed)).isZero();
		assertThat(DesignCheck.all(design("users>app-server-1", "app-server-1>database-1"), broken, PARTS)).extracting(InvalidDesignException.Issue::code)
			.containsExactly("needs");
	}

	/** From 40 to 160 a second, where one server takes 100. */
	@Test
	void anAutoscalerIsLateAndAScheduleIsNot() {
		Problem rush = problem(List.of(), all(Kind.READ, 40), new Flow(Kind.READ, 120, 10, 30));
		String[] board = { "users>load-balancer-1", "load-balancer-1>app-server-1", "app-server-1>database-1", "load-balancer-1>scaler-1" };
		Result late = run(rush, board);
		assertThat(at(late, 9, "app-server-1").size()).isEqualTo(1);
		assertThat(at(late, 12, "app-server-1").size()).isEqualTo(1);
		assertThat(at(late, 25, "app-server-1").size()).isGreaterThan(1.6);
		assertThat(sum(late, 10, 15, second -> second.late() + second.failed())).isPositive();
		assertThat(late.timeline().get(29).good()).isEqualTo(160, within(0.1));
		board[3] = "load-balancer-1>clock-1";
		Result ready = run(rush, board);
		assertThat(at(ready, 0, "app-server-1").size()).isEqualTo(4);
		assertThat(ready.overall().goodShare()).isEqualTo(1);
	}

	/** Servers that wait on a slow network are full of requests, and their processors have nothing to do. */
	@Test
	void anAutoscalerThatOnlyLooksAtTheProcessorDoesNotSeeServersThatWait() {
		Problem slow = problem(new Extras(null, null, null, null, 300.0), List.of(), all(Kind.READ, 90));
		String[] board = { "users>load-balancer-1", "load-balancer-1>app-server-1", "app-server-1>database-1", "load-balancer-1>cpu-scaler-1" };
		Result blind = run(slow, board);
		assertThat(at(blind, 29, "app-server-1").size()).isEqualTo(1);
		board[3] = "load-balancer-1>scaler-1";
		Result seeing = run(slow, board);
		assertThat(at(seeing, 29, "app-server-1").size()).isGreaterThan(1);
		assertThat(sum(seeing, 20, 30, Second::failed)).isLessThan(sum(blind, 20, 30, Second::failed));
	}

	/** A search costs the database 20 queries, so 60 of them are 1200 a second. The index copies 100 new records a second. */
	@Test
	void aSearchIndexFindsThingsFastAndFallsBehindWhenTooMuchIsNew() {
		Problem search = problem(List.of(), all(Kind.SEARCH, 60), all(Kind.WRITE, 10));
		assertThat(run(search, "users>app-server-1", "app-server-1>database-1").overall().goodShare()).isLessThan(0.6);
		String[] indexed = { "users>load-balancer-1", "load-balancer-1>app-server-1", "load-balancer-1>app-server-2", "app-server-1>database-1", "app-server-2>database-1",
				"app-server-1>search-index-1", "app-server-2>search-index-1", "database-1>search-index-1" };
		assertThat(run(search, indexed).overall().goodShare()).isEqualTo(1);
		Result behind = run(problem(List.of(), all(Kind.SEARCH, 20), all(Kind.WRITE, 150)), indexed);
		assertThat(at(behind, 20, "search-index-1").behindSeconds()).isGreaterThan(2);
		assertThat(behind.timeline().get(20).old()).isEqualTo(20, within(0.01));
	}

	/** One post a second goes into 10,000 feeds, where 100 fit. */
	@Test
	void aFamousPostFallsOutOfTheFeedsThatAreBuiltFromFewFollowers() {
		Problem posts = problem(List.of(), all(Kind.READ, 40), new Flow(Kind.WRITE, 1, 0, 30, null, 10_000), new Flow(Kind.WRITE, 1, 0, 30, null, 50));
		Result everyone = run(posts, "users>app-server-1", "app-server-1>database-1", "app-server-1>feeds-1", "database-1>feeds-1");
		assertThat(at(everyone, 10, "feeds-1").behindSeconds()).isGreaterThan(100);
		assertThat(everyone.timeline().get(10).old()).isEqualTo(40, within(0.01));
		Result few = run(posts, "users>app-server-1", "app-server-1>database-1", "app-server-1>short-feeds-1", "database-1>short-feeds-1");
		assertThat(sum(few, 0, 30, Second::old)).isZero();
	}

	@Test
	void onlyAnotherRegionSurvivesLosingTheFirst() {
		Problem dark = problem(List.of(hit(Effect.OUTAGE, null, 10, 22)), all(Kind.READ, 40), all(Kind.WRITE, 5));
		Result here = run(dark, "users>app-server-1", "app-server-1>database-1", "database-1>standby-1");
		assertThat(sum(here, 10, 22, Second::good)).isZero();
		assertThat(here.timeline().get(15).components()).allMatch(component -> component.state() == State.DOWN);
		Result warm = run(dark, "users>router-1", "router-1>app-server-1", "app-server-1>database-1", "router-1>region-1", "database-1>region-1");
		assertThat(sum(warm, 12, 22, Second::failed)).isZero();
		assertThat(at(warm, 5, "region-1").received()).as("it answers half the reads on a normal day").isEqualTo(20, within(0.01));
		Result cold = run(dark, "users>router-1", "router-1>app-server-1", "app-server-1>database-1", "router-1>cold-region-1", "database-1>cold-region-1");
		assertThat(at(cold, 5, "cold-region-1").received()).isZero();
		assertThat(sum(cold, 11, 15, Second::good)).isZero();
		assertThat(sum(cold, 17, 22, Second::failed)).isZero();
	}

	@Test
	void aStandbyStandsInForOneDatabaseAndCopiesNeedOne() {
		Problem any = problem(List.of(), all(Kind.READ, 40));
		List<String> links = new ArrayList<>(List.of("users>app-server-1", "app-server-1>database-1", "app-server-1>database-2", "database-1>standby-1"));
		assertThat(DesignCheck.all(design(links.toArray(String[]::new)), any, PARTS)).isEmpty();
		links.add("database-2>standby-1");
		assertThat(DesignCheck.all(design(links.toArray(String[]::new)), any, PARTS)).isNotEmpty();
		assertThat(Stream.of("search-index", "feeds")).allSatisfy(type -> assertThat(
				DesignCheck.all(design("users>app-server-1", "app-server-1>database-1", "app-server-1>" + type + "-1"), any, PARTS)).isNotEmpty());
	}
}
