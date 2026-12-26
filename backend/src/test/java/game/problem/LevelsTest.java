package game.problem;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;

import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.springframework.core.io.ClassPathResource;

import game.engine.Balance;
import game.engine.Components;
import game.engine.Engine;
import tools.jackson.databind.DeserializationFeature;
import tools.jackson.databind.json.JsonMapper;

/** Runs every problem file against the real engine and the real balance numbers. */
class LevelsTest {

	private static Levels levels;

	private static Engine engine;

	@BeforeAll
	static void load() throws IOException {
		JsonMapper json = JsonMapper.builder().enable(DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES).build();
		Components components = json.readValue(new ClassPathResource("components.json").getContentAsByteArray(),
				Components.class);
		Balance balance = json.readValue(new ClassPathResource("balance.json").getContentAsByteArray(), Balance.class);
		levels = new Levels(json, components);
		engine = new Engine(components, balance);
	}

	@Test
	void everyReferenceDesignScores85OrMore() {
		assertThat(levels.all()).isNotEmpty();
		for (Level level : levels.all()) {
			for (Level.Reference reference : level.referenceDesigns()) {
				assertThat(engine.run(reference.design(), level.complete(), level.seed()).score().total())
					.as(level.id() + ", " + reference.name())
					.isGreaterThanOrEqualTo(85);
			}
		}
	}

	@Test
	void everyStartingDesignScoresUnder50() {
		for (Level level : levels.all()) {
			if (!level.startingDesign().nodes().isEmpty()) {
				assertThat(engine.run(level.startingDesign(), level.complete(), level.seed()).score().total())
					.as(level.id())
					.isLessThan(50);
			}
		}
	}

	@Test
	void theKnownProblemLeavesOutTheHiddenParts() {
		Level level = levels.find("solo-2").orElseThrow();
		assertThat(level.known().failures()).isEmpty();
		assertThat(level.known().flows()).hasSize(level.complete().flows().size() - level.hiddenFlows().size());
	}
}
