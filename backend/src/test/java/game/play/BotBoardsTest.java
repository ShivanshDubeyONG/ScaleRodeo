package game.play;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.SplittableRandom;
import java.util.stream.Collectors;
import java.util.stream.IntStream;
import java.util.stream.Stream;

import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.springframework.core.io.ClassPathResource;

import game.engine.Balance;
import game.engine.Balance.BotLevel;
import game.engine.Components;
import game.engine.Design;
import game.engine.DesignCheck;
import game.engine.Engine;
import game.play.BotBoards.Prepared;
import game.problem.Cases;
import game.problem.Level;
import game.problem.Mode;
import game.search.Bot;
import tools.jackson.databind.json.JsonMapper;

/**
 * The boards that bots have built already. After a change to the engine, the numbers, a case or the bots, write them again and look at the
 * averages: {@code ./mvnw test -Dtest=BotBoardsTest -Dbots.write=true}
 */
class BotBoardsTest {

	private static final int EACH = 12;

	/** Twelve taken at random are too few to be as strong as the bot is, so they are chosen from this many. The bots that plan first take longer. */
	private static final int BUILT = EACH * 25;

	private static final int BUILT_WITH_A_PLAN = EACH * 10;

	/** How many matches decide how good a board is. */
	private static final int MATCHES = 8;

	/** Of the bots that plan first, because one of those takes a second or more. */
	private static final int CHECKED = 2;

	private record Strength(Level level, BotLevel plays, int picks) {

		String name() {
			return level.id() + " from " + plays.from();
		}
	}

	private static Components components;

	private static BotBoards boards;

	private static List<Strength> strengths;

	private static Engine engine;

	@BeforeAll
	static void load() throws Exception {
		JsonMapper json = new JsonMapper();
		components = json.readValue(new ClassPathResource("components.json").getContentAsByteArray(), Components.class);
		Balance balance = json.readValue(new ClassPathResource("balance.json").getContentAsByteArray(), Balance.class);
		engine = new Engine(components, balance);
		boards = new BotBoards(new Bot(engine, components, balance), balance, components, json);
		Cases cases = new Cases(json, components);
		strengths = new ArrayList<>();
		for (Level level : cases.of(Mode.CASUAL)) {
			balance.casual().bots().forEach(plays -> strengths.add(new Strength(level, plays, 0)));
		}
		for (Level level : cases.of(Mode.RANKED)) {
			Balance.Arena arena = balance.ranked().arena(level.chapter());
			arena.bots().forEach(plays -> strengths.add(new Strength(level, plays, arena.picks())));
		}
		if (Boolean.getBoolean("bots.write")) {
			write(json);
		}
	}

	private static Design build(Strength strength, long seed) {
		return boards.build(strength.level(), strength.plays(), strength.picks(), seed);
	}

	private static long seed(int number) {
		return new SplittableRandom(number).nextLong();
	}

	private static double average(Strength strength, Design design) {
		return IntStream.range(0, MATCHES).mapToLong(match -> seed(-1 - match)).mapToInt(seed -> engine.run(design, strength.level().complete(), seed).score().total()).average().orElseThrow();
	}

	/** Evenly from the worst to the best, so together they are as good as the bot. */
	private static List<Prepared> prepare(Strength strength) {
		record Built(Prepared board, double average) {
		}
		int count = strength.plays().plans() == null ? BUILT : BUILT_WITH_A_PLAN;
		List<Built> built = IntStream.range(0, count).parallel().mapToObj(number -> {
			Design design = build(strength, seed(number));
			return new Built(new Prepared(seed(number), design), average(strength, design));
		}).sorted(Comparator.comparingDouble(Built::average)).toList();
		int apart = count / EACH;
		List<Prepared> chosen = IntStream.range(0, EACH).mapToObj(i -> built.get(i * apart + apart / 2).board()).toList();
		System.out.printf(Locale.ENGLISH, "%s: %.1f on average, and %.1f for those chosen%n", strength.name(), built.stream().mapToDouble(Built::average).average().orElseThrow(),
				chosen.stream().mapToDouble(board -> average(strength, board.design())).average().orElseThrow());
		return chosen;
	}

	/** One board on each line. */
	private static void write(JsonMapper json) throws IOException {
		List<List<Prepared>> built = strengths.stream().map(BotBoardsTest::prepare).toList();
		for (Level level : strengths.stream().map(Strength::level).distinct().toList()) {
			String text = IntStream.range(0, strengths.size())
				.filter(i -> strengths.get(i).level().equals(level))
				.mapToObj(i -> "\"" + strengths.get(i).plays().from() + "\": [\n"
						+ built.get(i).stream().map(json::writeValueAsString).collect(Collectors.joining(",\n")) + "\n]")
				.collect(Collectors.joining(",\n", "{\n", "\n}\n"));
			for (String folder : List.of("src/main/resources/bots", "target/classes/bots")) {
				Files.writeString(Files.createDirectories(Path.of(folder)).resolve(level.id() + ".json"), text);
			}
		}
	}

	@Test
	void theyAreStillWhatTheBotsBuild() {
		strengths.parallelStream().forEach(strength -> {
			List<Prepared> before = boards.prepared(strength.level()).get(strength.plays().from());
			assertThat(before).as(strength.name()).hasSize(EACH);
			IntStream.range(0, strength.plays().plans() == null ? EACH : CHECKED)
				.parallel()
				.mapToObj(before::get)
				.forEach(board -> assertThat(build(strength, board.seed())).as("%s, seed %d. Write them again", strength.name(), board.seed()).isEqualTo(board.design()));
			assertThat(before).allSatisfy(board -> assertThat(DesignCheck.all(board.design(), strength.level().known(), components)).isEmpty());
		});
	}

	@Test
	void anOpponentIsOneOfThemAndNotAlwaysTheSame() {
		for (Strength strength : strengths) {
			List<Design> before = boards.prepared(strength.level()).get(strength.plays().from()).stream().map(Prepared::design).toList();
			List<Design> met = Stream.iterate(1L, seed -> seed * 31 + 7).limit(20).map(seed -> boards.any(strength.level(), strength.plays(), strength.picks(), seed)).toList();
			assertThat(met).as(strength.name()).isSubsetOf(before);
			assertThat(met.stream().distinct().count()).as(strength.name()).isGreaterThan(1);
			assertThat(boards.any(strength.level(), strength.plays(), strength.picks(), 7)).isEqualTo(boards.any(strength.level(), strength.plays(), strength.picks(), 7));
		}
	}

	/** A new case works without preparing anything. */
	@Test
	void aCaseWithoutThemGetsANewOne() {
		Strength first = strengths.getFirst();
		Level changed = first.level().offering(List.of("app-server", "database"));
		assertThat(boards.any(changed, first.plays(), first.picks(), 5)).isNotNull()
			.satisfies(design -> assertThat(DesignCheck.all(design, changed.known(), components)).isEmpty());
	}
}
