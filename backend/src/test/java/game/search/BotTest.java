package game.search;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.stream.LongStream;
import java.util.stream.Stream;

import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.springframework.core.io.ClassPathResource;

import game.engine.Balance;
import game.engine.Balance.Arena;
import game.engine.Balance.BotLevel;
import game.engine.Components;
import game.engine.Design;
import game.engine.Design.Link;
import game.engine.Design.Node;
import game.engine.DesignCheck;
import game.engine.Engine;
import game.problem.Cases;
import game.problem.Level;
import game.problem.Mode;
import tools.jackson.databind.json.JsonMapper;

/** The bots of Casual and Ranked matches, on the real cases with the real balance numbers. */
class BotTest {

	private static final int SEEDS = 60;

	/** Bots that plan first take a second or more for a match. */
	private static final int FEW_SEEDS = 16;

	private static Components components;

	private static Balance balance;

	private static Engine engine;

	private static Bot bot;

	private static List<Level> cases;

	@BeforeAll
	static void load() throws Exception {
		JsonMapper json = new JsonMapper();
		components = json.readValue(new ClassPathResource("components.json").getContentAsByteArray(), Components.class);
		balance = json.readValue(new ClassPathResource("balance.json").getContentAsByteArray(), Balance.class);
		engine = new Engine(components, balance);
		bot = new Bot(engine, components, balance);
		Cases both = new Cases(json, components);
		cases = Stream.of(Mode.values()).flatMap(mode -> both.of(mode).stream()).toList();
	}

	private static Design build(Level level, long seed, BotLevel strength) {
		return bot.play(level.startingDesign(), level.known(), isRanked(level) ? arena(level).picks() : 0, balance.ranked().free(), seed, strength);
	}

	private static boolean isRanked(Level level) {
		return level.id().startsWith("ranked-");
	}

	private static Arena arena(Level level) {
		return balance.ranked().arena(level.chapter());
	}

	/** Weakest first. Every arena has bots of its own. */
	private static List<BotLevel> bots(Level level) {
		return isRanked(level) ? arena(level).bots() : balance.casual().bots();
	}

	private static double average(Level level, BotLevel strength) {
		return LongStream.range(0, strength.plans() == null ? SEEDS : FEW_SEEDS)
			.map(number -> number * 7919 + 13) // seeds next to each other start alike
			.parallel()
			.mapToInt(seed -> engine.run(build(level, seed, strength), level.complete(), seed).score().total())
			.average()
			.orElseThrow();
	}

	@Test
	void theSameSeedGivesTheSameDesign() {
		for (Level level : cases) {
			for (long seed = 0; seed < 5; seed++) {
				BotLevel strongest = bots(level).getLast();
				assertThat(build(level, seed, strongest)).isEqualTo(build(level, seed, strongest));
			}
		}
	}

	@Test
	void differentSeedsGiveDifferentOpponents() {
		assertThat(LongStream.range(0, 20).mapToObj(seed -> build(cases.getFirst(), seed, balance.casual().botFor(balance.casual().startSkill()))).distinct().count()).isGreaterThan(3);
	}

	@Test
	void aBotBuildsOnlyWhatAPlayerCouldSubmit() {
		for (Level level : cases) {
			for (BotLevel strength : bots(level)) {
				LongStream.range(0, strength.plans() == null ? 6 : 2)
					.parallel()
					.forEach(seed -> assertThat(DesignCheck.all(build(level, seed, strength), level.known(), components)).isEmpty());
			}
		}
	}

	@Test
	void aStrongerBotScoresHigherOnAverageInEveryCase() {
		for (Level level : cases) {
			double weaker = -1;
			// With few seeds only the weakest and the strongest are far enough apart to compare.
			for (BotLevel strength : bots(level).getLast().plans() == null ? bots(level) : List.of(bots(level).getFirst(), bots(level).getLast())) {
				double average = average(level, strength);
				System.out.printf(Locale.ENGLISH, "%s, patience %d and %d tries: %.1f on average%n", level.id(), strength.patience(), strength.tries(), average);
				assertThat(average).as("%s, from %d", level.id(), strength.from()).isGreaterThan(weaker);
				weaker = average;
			}
		}
	}

	@Test
	void aHigherRatingNeverMeansAWeakerBot() {
		for (Arena arena : balance.ranked().arenas()) {
			assertThat(arena.bots()).extracting(BotLevel::from).isSorted().startsWith(0);
			assertThat(arena.bots()).extracting(BotLevel::patience).isSorted();
			assertThat(arena.bots()).extracting(BotLevel::tries).isSorted();
		}
		assertThat(balance.ranked().arena(1).botFor(799)).isEqualTo(balance.ranked().arena(1).botFor(800));
	}

	@Test
	void whereComponentsArePickedABotPicksAsManyAsAPlayerAndBuildsWithThose() {
		List<String> free = balance.ranked().free();
		for (Level level : cases.stream().filter(each -> isRanked(each) && arena(each).picks() > 0).toList()) {
			int most = arena(level).picks();
			for (BotLevel strength : bots(level)) {
				Set<List<String>> seen = ConcurrentHashMap.newKeySet();
				LongStream.range(0, strength.plans() == null ? 12 : 4).parallel().forEach(seed -> {
					Design start = new Design(List.of(new Node("app-server-1", "app-server"), new Node("database-1", "database")),
							List.of(new Link("users", "app-server-1"), new Link("app-server-1", "database-1")));
					List<String> picks = Bot.pick(bot.plan(start, level.known(), free, most, seed, strength), level.known(), free, most, seed);
					assertThat(picks).hasSize(most).doesNotHaveDuplicates().doesNotContainAnyElementsOf(free).isSubsetOf(level.offered());
					assertThat(build(level, seed, strength).nodes()).extracting(Node::type)
						.isSubsetOf(Stream.concat(free.stream(), picks.stream()).toList());
					seen.add(picks);
				});
				assertThat(seen).as("not the same picks every time").hasSizeGreaterThan(1);
			}
		}
	}

	/** It gets a problem without the hidden parts, so changing those cannot change what it does. */
	@Test
	void aBotDoesNotKnowTheHiddenParts() {
		for (Level level : cases) {
			assertThat(level.known().failures()).isEmpty();
			assertThat(level.known().flows()).isEqualTo(level.flows());
		}
	}

	/** Neither a queue nor a worker may stand alone, so a bot has to think of both at once. */
	@Test
	void aBotFindsTheMissingHalfOfTheSystemInArenaTwo() {
		Level level = cases.stream().filter(each -> each.id().equals("ranked-4")).findFirst().orElseThrow();
		assertThat(level.startingDesign().nodes()).extracting(Node::type).doesNotContain("queue", "worker");
		long found = LongStream.range(0, SEEDS)
			.map(number -> number * 7919 + 13)
			.filter(seed -> build(level, seed, bots(level).getLast()).nodes().stream().anyMatch(node -> node.type().equals("queue")))
			.count();
		assertThat(found).isGreaterThan(SEEDS * 3 / 4);
	}

	@Test
	void moreSkillNeverMeansAWeakerBot() {
		Balance.Casual rules = balance.casual();
		int before = 0;
		for (int skill = 0; skill <= rules.mostSkill(); skill += rules.skillStep()) {
			int ideas = rules.botFor(skill).most();
			assertThat(ideas).isGreaterThanOrEqualTo(before);
			before = ideas;
		}
		assertThat(before).isEqualTo(rules.bots().getLast().most());
	}
}
