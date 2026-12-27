package game.search;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;
import java.util.Locale;
import java.util.stream.LongStream;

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
import tools.jackson.databind.json.JsonMapper;

/** The bots of a Casual match, on the real cases with the real balance numbers. */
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
		bot = new Bot(engine, components);
		cases = new Cases(json, components).all();
	}

	private static Design build(Level level, long seed, int tries) {
		return bot.build(level.startingDesign(), level.known(), seed, tries);
	}

	private static double average(Level level, int tries) {
		return LongStream.range(0, SEEDS)
			.map(number -> number * 7919 + 13) // seeds next to each other start alike
			.parallel()
			.mapToInt(seed -> engine.run(build(level, seed, tries), level.complete(), seed).score().total())
			.average()
			.orElseThrow();
	}

	@Test
	void theSameSeedGivesTheSameDesign() {
		for (Level level : cases) {
			for (long seed = 0; seed < 5; seed++) {
				assertThat(build(level, seed, 20)).isEqualTo(build(level, seed, 20));
			}
		}
	}

	@Test
	void differentSeedsGiveDifferentOpponents() {
		assertThat(LongStream.range(0, 20).mapToObj(seed -> build(cases.getFirst(), seed, 3)).distinct().count()).isGreaterThan(3);
	}

	@Test
	void aBotBuildsOnlyWhatAPlayerCouldSubmit() {
		for (Level level : cases) {
			for (BotLevel strength : balance.casual().bots()) {
				for (long seed = 0; seed < 6; seed++) {
					assertThat(DesignCheck.all(build(level, seed, strength.tries()), level.known(), components)).isEmpty();
				}
			}
		}
	}

	@Test
	void aStrongerBotScoresHigherOnAverageInEveryCase() {
		for (Level level : cases) {
			double weaker = -1;
			for (BotLevel strength : balance.casual().bots()) {
				double average = average(level, strength.tries());
				System.out.printf(Locale.ENGLISH, "%s, %d tries: %.1f on average%n", level.id(), strength.tries(), average);
				assertThat(average).as("%s, %d tries", level.id(), strength.tries()).isGreaterThan(weaker);
				weaker = average;
			}
		}
	}

	@Test
	void moreSkillNeverMeansAWeakerBot() {
		Balance.Casual rules = balance.casual();
		int before = 0;
		for (int skill = 0; skill <= rules.mostSkill(); skill += rules.skillStep()) {
			int tries = rules.botFor(skill).tries();
			assertThat(tries).isGreaterThanOrEqualTo(before);
			before = tries;
		}
		assertThat(before).isEqualTo(rules.bots().getLast().tries());
	}
}
