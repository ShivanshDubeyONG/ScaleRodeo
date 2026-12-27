package game.problem;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.LocalDate;
import java.util.List;

import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.springframework.core.io.ClassPathResource;
import org.springframework.core.io.support.PathMatchingResourcePatternResolver;

import game.engine.Balance;
import game.engine.Components;
import game.engine.Design;
import game.engine.Engine;
import game.engine.Result;
import game.problem.DailyBugs.DailyBug;
import game.problem.DailyBugs.Fix;
import tools.jackson.databind.json.JsonMapper;

class DailyBugsTest {

	private static DailyBugs bugs;

	private static Engine engine;

	private static Components components;

	@BeforeAll
	static void load() throws Exception {
		JsonMapper json = new JsonMapper();
		components = json.readValue(new ClassPathResource("components.json").getContentAsByteArray(), Components.class);
		engine = new Engine(components, json.readValue(new ClassPathResource("balance.json").getContentAsByteArray(), Balance.class));
		bugs = new DailyBugs(json, components, engine,
				new PathMatchingResourcePatternResolver().getResources("classpath:problems/daily/*.json"));
	}

	private static Result run(DailyBug bug, Design design) {
		return engine.run(design, bug.problem().complete(), bug.problem().seed());
	}

	@Test
	void theirScoresAreTheOnesInThePlan() {
		assertThat(bugs.all()).extracting(DailyBug::scores)
			.containsExactly(List.of(33, 32, 99), List.of(99, 49, 40), List.of(48, 100, 47));
	}

	@Test
	void oneFixIsClearlyBestAndTheBoardReallyIsBroken() {
		for (DailyBug bug : bugs.all()) {
			String id = bug.problem().id();
			Result broken = run(bug, bug.problem().startingDesign());
			assertThat(broken.overall().goalMet()).as(id).isFalse();
			assertThat(bug.options()).as(id).hasSize(3);
			for (int i = 0; i < bug.options().size(); i++) {
				Result result = run(bug, bug.options().get(i).design());
				assertThat(result.overall().goalMet()).as(id + ", " + bug.options().get(i).text()).isEqualTo(i == bug.best());
				if (i != bug.best()) {
					assertThat(bug.scores().get(bug.best()) - bug.scores().get(i)).as(id).isGreaterThan(40);
				}
			}
		}
	}

	@Test
	void theBestFixIsNotAlwaysInTheSamePlace() {
		assertThat(bugs.all().stream().map(DailyBug::best).distinct()).hasSize(3);
	}

	@Test
	void twoDifferentDesignsScoreWellAndOneOfThemIsTheBestFix() {
		for (DailyBug bug : bugs.all()) {
			Level problem = bug.problem();
			assertThat(problem.referenceDesigns()).extracting(Level.Reference::design).doesNotHaveDuplicates().hasSizeGreaterThanOrEqualTo(2)
				.contains(bug.options().get(bug.best()).design());
			problem.referenceDesigns().forEach(reference -> assertThat(run(bug, reference.design()).score().total())
				.as(problem.id() + ", " + reference.name())
				.isGreaterThanOrEqualTo(85));
		}
	}

	@Test
	void nothingTheFixesUseIsMissingFromThePuzzle() {
		for (DailyBug bug : bugs.all()) {
			assertThat(bug.options()).extracting(Fix::text).doesNotHaveDuplicates();
			assertThat(bug.problem().needsAccount()).isTrue();
			assertThat(bug.problem().hiddenFlows()).isEmpty();
		}
	}

	@Test
	void theyTakeTurnsByDate() {
		LocalDate day = LocalDate.of(2026, 12, 30);
		List<String> week = day.datesUntil(day.plusDays(7)).map(each -> bugs.turn(each).problem().id()).toList();
		assertThat(week.subList(0, 3)).doesNotHaveDuplicates();
		assertThat(week.subList(3, 6)).isEqualTo(week.subList(0, 3));
		assertThat(bugs.turn(day)).isEqualTo(bugs.turn(day));
		assertThat(bugs.turn(LocalDate.of(1969, 12, 31))).isNotNull();
	}
}
