package game.engine;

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
import java.util.stream.Stream;

import org.assertj.core.data.Offset;
import org.junit.jupiter.api.Test;

import game.engine.Design.Link;
import game.engine.Design.Node;
import game.engine.Problem.Effect;
import game.engine.Problem.Failure;
import game.engine.Problem.Flow;
import game.engine.Problem.Kind;
import game.engine.Result.Ids;
import game.engine.Result.Second;
import game.engine.Result.State;

/** Records that need a number nobody else has. The numbers in here follow from Fixtures. */
class UniqueIdsTest {

	private static final Offset<Double> TINY = offset(1e-9);

	private static final Flow WRITES = new Flow(Kind.WRITE, 20, 0, 30);

	private static final Flow READS = new Flow(Kind.READ, 10, 0, 30);

	private static final String[] TWO_SHARDS = { "users>app-server-1", "app-server-1>sharding", "sharding>database-1",
			"sharding>database-2" };

	private static Problem problem(boolean uniqueIds, List<Failure> failures, Flow... flows) {
		return new Problem(30, List.of(flows), 0, Map.of(), 1, 1, 0, 2, 0, 0, failures, 300, 0.95, 900, 100,
				COMPONENTS.components().stream().map(Component::type).toList(), Map.of(), null, uniqueIds);
	}

	private static Result run(Problem problem, String... links) {
		return ENGINE.run(design(links), problem, 1);
	}

	private static String[] twoShardsAnd(String... more) {
		return Stream.concat(Stream.of(TWO_SHARDS), Stream.of(more)).toArray(String[]::new);
	}

	@Test
	void twoDatabasesThatCountForThemselvesHandOutEveryNumberTwice() {
		Result result = run(problem(true, List.of(), WRITES, READS), TWO_SHARDS);
		Second first = result.timeline().getFirst();
		assertThat(at(result, 0, "database-1").ids().last()).isEqualTo(10, TINY);
		assertThat(at(result, 0, "database-2").ids().last()).isEqualTo(10, TINY);
		assertThat(at(result, 0, "database-1").ids().taken()).isEqualTo(5, TINY);
		assertThat(first.good()).as("10 reads and 10 of 20 writes").isEqualTo(20, TINY);
		assertThat(first.failed()).isEqualTo(10, TINY);
		// Half of the refused ones come back, get a new number each, and half of those are taken again.
		assertThat(result.timeline().get(1).retries()).isEqualTo(5, TINY);
		assertThat(result.timeline().get(1).failed()).isEqualTo(12.5, TINY);
		assertThat(at(result, 1, "database-1").ids().last()).as("a refused write used up its number").isEqualTo(22.5, TINY);
		assertThat(at(result, 1, "database-1").state()).isEqualTo(State.STRUGGLING);
	}

	@Test
	void whatIsAcceptedNeverExceedsTheNumbersThereAre() {
		Result result = run(problem(true, List.of(), WRITES), TWO_SHARDS);
		double accepted = 0;
		for (Second second : result.timeline()) {
			accepted += second.good() + second.late();
			assertThat(accepted).isEqualTo(at(result, second.second(), "database-1").ids().last(), offset(1e-6));
		}
	}

	@Test
	void oneDatabaseNeverRepeatsItself() {
		Result result = run(problem(true, List.of(), WRITES), "users>app-server-1", "app-server-1>database-1");
		assertThat(result.timeline()).allMatch(second -> second.failed() == 0);
		assertThat(at(result, 29, "database-1").ids()).isEqualTo(new Ids(null, at(result, 29, "database-1").ids().last(), 0));
	}

	@Test
	void threeDatabasesWasteTwoOfThreeNumbers() {
		Result result = run(problem(true, List.of(), WRITES), twoShardsAnd("sharding>database-3"));
		assertThat(result.timeline().getFirst().failed()).isEqualTo(20 * 2 / 3.0, TINY);
	}

	@Test
	void anIdGeneratorMakesEveryNumberUnique() {
		Result result = run(problem(true, List.of(), WRITES, READS), twoShardsAnd("app-server-1>id-generator-1"));
		assertThat(result.timeline()).allMatch(second -> second.failed() == 0 && StrictMath.abs(second.good() - 30) < 1e-9);
		assertThat(at(result, 1, "id-generator-1").ids()).isEqualTo(new Ids(1, 40, 0));
		assertThat(at(result, 1, "id-generator-1").received()).as("reads need no number").isEqualTo(20, TINY);
		assertThat(at(result, 1, "database-1").ids()).as("the databases no longer count").isNull();
	}

	@Test
	void twoIdGeneratorsShareTheWorkUnderDifferentNumbers() {
		Result result = run(problem(true, List.of(), WRITES),
				twoShardsAnd("app-server-1>id-generator-1", "app-server-1>id-generator-2"));
		assertThat(result.timeline()).allMatch(second -> second.failed() == 0);
		assertThat(at(result, 0, "id-generator-1").ids()).isEqualTo(new Ids(1, 10, 0));
		assertThat(at(result, 0, "id-generator-2").ids()).isEqualTo(new Ids(2, 10, 0));
	}

	@Test
	void aServerThatDoesNotAskStillGetsTakenNumbers() {
		Result result = run(problem(true, List.of(), WRITES), "users>load-balancer-1", "load-balancer-1>app-server-1",
				"load-balancer-1>app-server-2", "app-server-1>sharding", "app-server-2>sharding", "sharding>database-1",
				"sharding>database-2", "app-server-1>id-generator-1");
		assertThat(result.timeline().getFirst().failed()).as("half of what server 2 writes").isEqualTo(5, TINY);
	}

	@Test
	void withoutAnIdGeneratorNothingIsWrittenAndASecondOneTakesOver() {
		Failure down = new Failure(Effect.KILL, "id-generator", 10, 15, 1);
		Problem problem = problem(true, List.of(down), WRITES, READS);
		Result alone = run(problem, twoShardsAnd("app-server-1>id-generator-1"));
		assertThat(at(alone, 10, "id-generator-1").state()).isEqualTo(State.DOWN);
		assertThat(at(alone, 10, "id-generator-1").errors()).isEqualTo(20, TINY);
		assertThat(alone.timeline().get(10).failed()).isEqualTo(20, TINY);
		assertThat(alone.timeline().get(10).good()).as("reads go on").isEqualTo(10, TINY);
		assertThat(alone.timeline().get(20).failed()).as("failures do not pile up").isZero();

		Result spare = run(problem, twoShardsAnd("app-server-1>id-generator-1", "app-server-1>id-generator-2"));
		assertThat(spare.timeline()).allMatch(second -> second.failed() == 0);
	}

	@Test
	void aWriteKeepsItsNumberWhileItWaitsForTheDatabase() {
		Failure slow = new Failure(Effect.SLOW, "database", 5, 12, 200);
		Result result = run(problem(true, List.of(slow), WRITES, READS), twoShardsAnd("app-server-1>id-generator-1"));
		assertThat(result.timeline()).anyMatch(second -> second.late() > 0);
		assertThat(result.timeline()).flatExtracting(Second::components)
			.filteredOn(component -> component.type().equals("database"))
			.allMatch(component -> component.ids() == null);
	}

	@Test
	void anIdGeneratorThatIsFullRefusesTheRest() {
		// Room for 100 a second, and one server cannot send more than that.
		Result result = run(problem(true, List.of(), new Flow(Kind.WRITE, 150, 0, 30)), "users>load-balancer-1",
				"load-balancer-1>app-server-1", "load-balancer-1>app-server-2", "app-server-1>sharding", "app-server-2>sharding",
				"sharding>database-1", "sharding>database-2", "app-server-1>id-generator-1", "app-server-2>id-generator-1");
		assertThat(at(result, 0, "id-generator-1").errors()).isEqualTo(50, offset(1e-6));
		assertThat(at(result, 0, "id-generator-1").state()).isEqualTo(State.STRUGGLING);
		assertThat(at(result, 0, "id-generator-1").ids().last()).isEqualTo(100, offset(1e-6));
		assertThat(result.timeline().getFirst().failed()).isEqualTo(50, offset(1e-6));
	}

	@Test
	void whereNumbersDoNotMatterNothingChanges() {
		Result result = run(problem(false, List.of(), WRITES, READS), TWO_SHARDS);
		assertThat(result.timeline()).allMatch(second -> second.failed() == 0);
		assertThat(result.timeline().getFirst().components()).allMatch(component -> component.ids() == null);
	}

	@Test
	void nothingIsLostOrMadeUp() {
		for (int databases = 1; databases <= 4; databases++) {
			List<String> links = new ArrayList<>(List.of("users>app-server-1", "app-server-1>sharding"));
			for (int i = 1; i <= databases; i++) {
				links.add("sharding>database-" + i);
			}
			for (Second second : run(problem(true, List.of(), WRITES, READS), links.toArray(String[]::new)).timeline()) {
				assertThat(second.good() + second.late() + second.old() + second.failed())
					.isEqualTo(second.newRequests() + second.retries(), offset(1e-6));
			}
		}
	}

	@Test
	void theOrderADesignIsBuiltInDoesNotMatter() {
		Design built = design(twoShardsAnd("app-server-1>id-generator-1", "app-server-1>id-generator-2", "app-server-1>cache"));
		Problem problem = problem(true, List.of(new Failure(Effect.KILL, "id-generator", 5, 9, 1)), WRITES, READS);
		Result expected = ENGINE.run(built, problem, 7);
		assertThat(ENGINE.run(built, problem, 7)).isEqualTo(expected);
		for (int seed = 0; seed < 5; seed++) {
			List<Node> nodes = new ArrayList<>(built.nodes());
			List<Link> links = new ArrayList<>(built.links());
			Collections.shuffle(nodes, new Random(seed));
			Collections.shuffle(links, new Random(seed));
			assertThat(ENGINE.run(new Design(nodes, links), problem, 7)).isEqualTo(expected);
		}
	}
}
