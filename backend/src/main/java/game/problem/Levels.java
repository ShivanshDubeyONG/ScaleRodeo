package game.problem;

import java.io.IOException;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;

import org.springframework.core.io.Resource;
import org.springframework.core.io.support.PathMatchingResourcePatternResolver;
import org.springframework.stereotype.Component;

import game.engine.Components;
import game.engine.DesignCheck;
import game.engine.Problem.Flow;
import game.engine.Problem.Move;
import game.engine.Role;
import tools.jackson.databind.json.JsonMapper;

/** The Solo levels. Loads every problem file at startup, and refuses to start with a broken one. */
@Component
public class Levels {

	private final List<Level> levels;

	public Levels(JsonMapper json, Components components) throws IOException {
		levels = load("solo", json, components);
	}

	/** Every problem in one folder, by number. */
	static List<Level> load(String folder, JsonMapper json, Components components) throws IOException {
		List<Level> levels = new ArrayList<>();
		for (Resource file : new PathMatchingResourcePatternResolver().getResources("classpath:problems/" + folder + "/*.json")) {
			Level level = json.readValue(file.getContentAsByteArray(), Level.class);
			List<String> problems = check(level, components);
			if (!problems.isEmpty()) {
				throw new IllegalStateException(file.getFilename() + ": " + problems);
			}
			levels.add(level);
		}
		levels.sort(Comparator.comparingInt(Level::number));
		Set<String> ids = new HashSet<>();
		levels.forEach(level -> {
			if (!ids.add(level.id())) {
				throw new IllegalStateException("Two problem files share the id " + level.id());
			}
		});
		return List.copyOf(levels);
	}

	public List<Level> all() {
		return levels;
	}

	public Optional<Level> find(String id) {
		return levels.stream().filter(level -> level.id().equals(id)).findFirst();
	}

	static List<String> check(Level level, Components components) {
		List<String> problems = new ArrayList<>();
		require(problems, "id", level.id());
		require(problems, "title", level.title());
		require(problems, "story", level.story());
		require(problems, "goal", level.goal());
		require(problems, "lesson", level.lesson());
		require(problems, "simplified", level.simplified());
		require(problems, "source", level.source() == null ? null : level.source().url());
		require(problems, "flows", level.flows());
		require(problems, "offered", level.offered());
		require(problems, "referenceDesigns", level.referenceDesigns());
		if (level.hiddenFlows() == null || level.popular() == null || level.failures() == null || level.limits() == null
				|| level.startingDesign() == null) {
			problems.add("hiddenFlows, popular, failures, limits and startingDesign must be present");
		}
		if (!problems.isEmpty()) {
			return problems;
		}
		if (level.chapter() < 1 || level.seconds() <= 0 || level.delayLimitMs() <= 0 || level.target() <= 0.5 || level.target() > 1
				|| level.goodCost() >= level.budget()) {
			problems.add("chapter, seconds, delayLimitMs, target or goodCost is out of range");
		}
		if (level.queriesPerRead() <= 0 || level.queriesPerWrite() <= 0 || level.distanceMs() < 0
				|| level.maxLagSeconds() < 0 || level.maxWaitSeconds() < 0
				|| level.fairWithinSeconds() < 0) {
			problems.add("queriesPerRead, queriesPerWrite, distanceMs, maxLagSeconds, maxWaitSeconds or fairWithinSeconds"
					+ " is out of range");
		}
		level.popular().forEach((kind, popular) -> {
			if (popular.share() < 0 || popular.share() > 1 || popular.items() <= 0
					|| popular.leavesEvery() != null && popular.leavesEvery() <= 0) {
				problems.add("bad popular " + kind);
			}
		});
		for (Flow flow : level.complete().flows()) {
			if (flow.perSecond() <= 0 || flow.from() >= flow.to()
					|| flow.callers() != null && flow.callers() <= 0) {
				problems.add("bad flow " + flow);
			}
			// A design is checked against the known traffic, so a hidden kind could have nowhere to go.
			if (level.flows().stream().noneMatch(known -> known.kind() == flow.kind())) {
				problems.add("hidden traffic of a kind the player is not told about: " + flow.kind());
			}
		}
		for (String type : level.offered()) {
			if (components.find(type) == null) {
				problems.add("offers an unknown component, " + type);
			}
			else if (components.find(type).role() == Role.ROOM && level.maxWaitSeconds() == 0) {
				problems.add("offers " + type + " but does not say how long people wait");
			}
			else if (components.find(type).role() == Role.SHEDDER && level.complete().extras().critical().isEmpty()) {
				problems.add("offers " + type + " but does not say what is critical");
			}
		}
		Move move = level.move();
		if (move != null && (move.from().isEmpty() || move.records() <= 0 || move.copyPerSecond() <= 0
				|| move.earlyAt() < 0 || move.pauseMs() < 0)) {
			problems.add("move is out of range");
		}
		if (!level.startingDesign().nodes().isEmpty()) {
			DesignCheck.all(level.startingDesign(), level.known(), components)
				.forEach(issue -> problems.add("startingDesign: " + issue.message()));
		}
		for (Level.Reference reference : level.referenceDesigns()) {
			DesignCheck.all(reference.design(), level.known(), components)
				.forEach(issue -> problems.add(reference.name() + ": " + issue.message()));
		}
		return problems;
	}

	private static void require(List<String> problems, String name, Object value) {
		if (value == null || (value instanceof String text && text.isBlank())
				|| (value instanceof List<?> list && list.isEmpty())) {
			problems.add(name + " is missing");
		}
	}
}
