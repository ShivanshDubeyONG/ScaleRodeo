package game.search;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;
import java.util.Locale;
import java.util.stream.LongStream;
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
import game.problem.Cases;
import game.problem.Level;
import game.problem.Mode;
import tools.jackson.databind.json.JsonMapper;

/** The bots of Casual and Ranked matches, on the real cases with the real balance numbers. */
class BotTest {

	private static final int SEEDS = 60;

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
		return bot.build(level.startingDesign(), level.known(), seed, strength);
	}

	/** Weakest first. Ranked has bots of its own. */
	private static List<BotLevel> bots(Level level) {
		return level.id().startsWith("ranked-") ? balance.ranked().bots() : balance.casual().bots();
	}

	private static double average(Level level, BotLevel strength) {
		return LongStream.range(0, SEEDS)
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
				for (long seed = 0; seed < 6; seed++) {
					assertThat(DesignCheck.all(build(level, seed, strength), level.known(), components)).isEmpty();
				}
			}
		}
	}

	@Test
	void aStrongerBotScoresHigherOnAverageInEveryCase() {
		for (Level level : cases) {
			double weaker = -1;
			for (BotLevel strength : bots(level)) {
				double average = average(level, strength);
				System.out.printf(Locale.ENGLISH, "%s, patience %d and %d tries: %.1f on average%n", level.id(), strength.patience(), strength.tries(), average);
				assertThat(average).as("%s, from %d", level.id(), strength.from()).isGreaterThan(weaker);
				weaker = average;
			}
		}
	}

	@Test
	void aHigherRatingNeverMeansAWeakerBot() {
		assertThat(balance.ranked().bots()).extracting(BotLevel::from).isSorted().startsWith(0);
		assertThat(balance.ranked().bots()).extracting(BotLevel::patience).isSorted();
		assertThat(balance.ranked().bots()).extracting(BotLevel::tries).isSorted();
		assertThat(balance.ranked().botFor(799)).isEqualTo(balance.ranked().botFor(800));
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
