package game.play;

import java.time.Clock;
import java.time.LocalDate;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import game.engine.Components;
import game.engine.Design;
import game.engine.Engine;
import game.engine.InvalidDesignException.Issue;
import game.engine.Result;
import game.engine.Result.Overall;
import game.engine.Result.Second;
import game.play.DailyAnswers.DailyAnswer;
import game.play.Errors.Rejection;
import game.play.LevelController.LevelView;
import game.play.LevelController.TestResult;
import game.problem.DailyBugs;
import game.problem.DailyBugs.DailyBug;
import game.problem.DailyBugs.Fix;
import game.problem.Level;

/** Daily Bug: one broken board a day, the same for everyone, and one try. The day is the date in UTC on this server. */
@RestController
@RequestMapping("/api/daily")
class DailyController {

	/**
	 * @param day the day the player was looking at
	 * @param puzzle the id of the puzzle the player was looking at
	 */
	record Choice(LocalDate day, String puzzle, Integer option) {
	}

	record Fixed(Design design, Overall overall, List<Second> timeline) {
	}

	/** @param scores what each fix gets, in the order of the options */
	record Outcome(int choice, int best, boolean solved, List<Integer> scores, Fixed fixed, String lesson, Level.Source source) {
	}

	/**
	 * @param broken how the board does as it is
	 * @param outcome null until this player has answered, and with it everything that gives the answer away
	 */
	record DailyView(LocalDate day, LevelView problem, List<String> options, TestResult broken, int streak, Outcome outcome) {
	}

	private final DailyBugs bugs;

	private final DailyAnswers answers;

	private final Components components;

	private final Engine engine;

	private final Clock clock;

	DailyController(DailyBugs bugs, DailyAnswers answers, Components components, Engine engine, Clock clock) {
		this.bugs = bugs;
		this.answers = answers;
		this.components = components;
		this.engine = engine;
		this.clock = clock;
	}

	@GetMapping
	DailyView show() {
		return view(account(), LocalDate.now(clock));
	}

	@PostMapping(consumes = MediaType.APPLICATION_JSON_VALUE)
	ResponseEntity<?> answer(@RequestBody Choice choice) {
		UUID account = account();
		LocalDate today = LocalDate.now(clock);
		if (!today.equals(choice.day())) {
			return refuse(HttpStatus.CONFLICT, "new_day", "That puzzle's day is over, so nothing was sent. This is today's.");
		}
		DailyBug bug = on(today);
		if (!bug.problem().id().equals(choice.puzzle())) {
			return refuse(HttpStatus.CONFLICT, "other_puzzle", "That is not today's puzzle, so nothing was sent. This is today's.");
		}
		if (choice.option() == null || choice.option() < 0 || choice.option() >= bug.options().size()) {
			return refuse(HttpStatus.UNPROCESSABLE_CONTENT, "bad_option", "Pick one of the fixes.");
		}
		if (!answers.save(account, new DailyAnswer(today, bug.problem().id(), choice.option(), choice.option() == bug.best()))) {
			return refuse(HttpStatus.CONFLICT, "answered", "You already used today's try. This is how it went.");
		}
		return ResponseEntity.ok(view(account, today));
	}

	private static UUID account() {
		Guests.mustBeSignedIn();
		return Guests.signedIn().orElseThrow().guestId();
	}

	/** The puzzle of this day, the same for everyone from the first request on. */
	private DailyBug on(LocalDate day) {
		return bugs.find(answers.puzzleOf(day, bugs.turn(day).problem().id())).orElseThrow();
	}

	private DailyView view(UUID account, LocalDate day) {
		Optional<DailyAnswer> answer = answers.find(account, day);
		DailyBug bug = answer.map(given -> bugs.find(given.puzzleId()).orElseThrow()).orElseGet(() -> on(day));
		Result broken = run(bug, bug.problem().startingDesign());
		return new DailyView(day, LevelView.of(bug.problem(), components, null), bug.options().stream().map(Fix::text).toList(),
				new TestResult(broken.overall(), broken.timeline()), answers.streak(account, day),
				answer.map(given -> outcome(bug, given)).orElse(null));
	}

	private Outcome outcome(DailyBug bug, DailyAnswer answer) {
		Design best = bug.options().get(bug.best()).design();
		Result fixed = run(bug, best);
		return new Outcome(answer.choice(), bug.best(), answer.solved(), bug.scores(),
				new Fixed(best, fixed.overall(), fixed.timeline()), bug.problem().lesson(), bug.problem().source());
	}

	private Result run(DailyBug bug, Design design) {
		return engine.run(design, bug.problem().complete(), bug.problem().seed());
	}

	private static ResponseEntity<Rejection> refuse(HttpStatus status, String code, String message) {
		return ResponseEntity.status(status).body(new Rejection(List.of(new Issue(code, message))));
	}
}
