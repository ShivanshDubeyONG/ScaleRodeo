package game.problem;

import java.io.IOException;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Optional;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.core.io.Resource;
import org.springframework.stereotype.Component;

import game.engine.Components;
import game.engine.Design;
import game.engine.DesignCheck;
import game.engine.Engine;
import tools.jackson.databind.json.JsonMapper;

/** The puzzles of Daily Bug. A file has a broken board and some fixes. Which fix is best is never written down: the engine says. */
@Component
public class DailyBugs {

	/** @param design the whole board with this fix */
	public record Fix(String text, Design design) {
	}

	private record File(Level problem, List<Fix> options) {
	}

	/**
	 * @param problem its starting design is the broken board, and its lesson the explanation
	 * @param scores what the engine gives each fix, in the same order
	 */
	public record DailyBug(Level problem, List<Fix> options, List<Integer> scores) {

		/** Which fix has the highest score. */
		public int best() {
			return scores.indexOf(scores.stream().max(Comparator.naturalOrder()).orElseThrow());
		}
	}

	private final List<DailyBug> bugs;

	public DailyBugs(JsonMapper json, Components components, Engine engine, @Value("classpath:problems/daily/*.json") Resource[] files)
			throws IOException {
		List<DailyBug> found = new ArrayList<>();
		for (Resource resource : files) {
			File file = json.readValue(resource.getContentAsByteArray(), File.class);
			Level problem = file.problem();
			List<String> problems = new ArrayList<>(Levels.check(problem, components));
			file.options().forEach(fix -> DesignCheck.all(fix.design(), problem.complete(), components)
				.forEach(issue -> problems.add(fix.text() + ": " + issue.message())));
			if (!problems.isEmpty()) {
				throw new IllegalStateException("daily/" + resource.getFilename() + ": " + problems);
			}
			List<Integer> scores = file.options()
				.stream()
				.map(fix -> engine.run(fix.design(), problem.complete(), problem.seed()).score().total())
				.toList();
			DailyBug bug = new DailyBug(problem, file.options(), scores);
			if (scores.stream().filter(score -> score.equals(scores.get(bug.best()))).count() != 1) {
				throw new IllegalStateException("daily/" + resource.getFilename() + ": two fixes are equally good, " + scores);
			}
			found.add(bug);
		}
		found.sort(Comparator.comparingInt(bug -> bug.problem().number()));
		bugs = List.copyOf(found);
	}

	public List<DailyBug> all() {
		return bugs;
	}

	/** Whose turn it is. A new file changes the turns, so the first request of a day writes this down for everyone. */
	public DailyBug turn(LocalDate day) {
		return bugs.get((int) Math.floorMod(day.toEpochDay(), (long) bugs.size()));
	}

	public Optional<DailyBug> find(String id) {
		return bugs.stream().filter(bug -> bug.problem().id().equals(id)).findFirst();
	}
}
