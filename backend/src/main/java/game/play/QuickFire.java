package game.play;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.SplittableRandom;
import java.util.TreeMap;

import game.engine.Balance;
import game.engine.Balance.QuickLevel;

/**
 * The tiebreaker: a few questions, for both at the same time. When each one opens and closes is fixed from the moment the
 * round starts, so a reload, a lost connection or an answer that comes early changes nothing for the other player.
 *
 * @param questions all there are. Which ones a match gets follows from its seed
 */
public record QuickFire(Balance.Quick rules, List<Question> questions) {

	/** What the seed is mixed with, so the questions have nothing to do with the traffic. */
	private static final long QUESTIONS = 0x51_1C_4F_19L;

	private static final long BOT = 0x0B_07_A5_35L;

	/** @param why shown with the right answer */
	public record Question(String id, String question, String right, List<String> wrong, String why) {
	}

	/** @param ms from when the question opened until the server had the answer */
	record Reply(int choice, int ms) {
	}

	/** Who gets the point for a question. */
	enum Point {
		YOU, THEM, NOBODY
	}

	/**
	 * A question the way both players of a match get it.
	 *
	 * @param right place of the right answer in the options
	 */
	record Asked(String id, String question, List<String> options, int right, String why) {
	}

	/**
	 * Where a round is.
	 *
	 * @param question the latest one that opened, -1 before the first
	 * @param open whether it takes answers now. Otherwise its answers are shown
	 * @param msLeft until this changes
	 */
	record Step(int question, boolean open, long msLeft) {
	}

	/** Which questions a new round gets, by id. */
	List<String> draw(long seed) {
		List<String> ids = new ArrayList<>(questions.stream().map(Question::id).toList());
		Collections.shuffle(ids, new SplittableRandom(seed ^ QUESTIONS));
		return List.copyOf(ids.subList(0, rules.questions()));
	}

	/** Null if this question is no longer in the bank. */
	Asked ask(String id, long seed) {
		return questions.stream().filter(question -> question.id().equals(id)).findFirst().map(question -> {
			List<String> options = new ArrayList<>(question.wrong());
			options.add(question.right());
			Collections.shuffle(options, new SplittableRandom(seed ^ id.hashCode()));
			return new Asked(id, question.question(), options, options.indexOf(question.right()), question.why());
		}).orElse(null);
	}

	private int each() {
		return rules.answerSeconds() + rules.showSeconds();
	}

	long totalMs() {
		return 1000L * (rules.introSeconds() + rules.questions() * each());
	}

	int opensAfterSeconds(int question) {
		return rules.introSeconds() + question * each();
	}

	Step step(long ms) {
		long since = ms - 1000L * rules.introSeconds();
		if (since < 0) {
			return new Step(-1, false, -since);
		}
		int question = (int) Math.min(rules.questions() - 1, since / (1000L * each()));
		long into = since - 1000L * question * each();
		boolean open = into < 1000L * rules.answerSeconds();
		return new Step(question, open, Math.max(0, 1000L * (open ? rules.answerSeconds() : each()) - into));
	}

	/** The only right answer gets the point. If both are right, the faster one does, and nobody if they are equally fast. */
	static Point point(int right, Reply yours, Reply theirs) {
		boolean you = yours != null && yours.choice() == right;
		boolean they = theirs != null && theirs.choice() == right;
		if (you && they) {
			return yours.ms() < theirs.ms() ? Point.YOU : theirs.ms() < yours.ms() ? Point.THEM : Point.NOBODY;
		}
		return you ? Point.YOU : they ? Point.THEM : Point.NOBODY;
	}

	/** Questions won minus questions lost. */
	int lead(List<String> asked, long seed, Map<Integer, Reply> yours, Map<Integer, Reply> theirs) {
		int lead = 0;
		for (int i = 0; i < asked.size(); i++) {
			Asked question = ask(asked.get(i), seed);
			Point point = question == null ? Point.NOBODY : point(question.right(), yours.get(i), theirs.get(i));
			lead += point == Point.YOU ? 1 : point == Point.THEM ? -1 : 0;
		}
		return lead;
	}

	/** What a bot will answer to every question, and when. It always answers in time, and is right as often as its level is. */
	Map<Integer, Reply> bot(List<String> asked, long seed, QuickLevel level) {
		SplittableRandom random = new SplittableRandom(seed ^ BOT);
		Map<Integer, Reply> answers = new TreeMap<>();
		for (int i = 0; i < asked.size(); i++) {
			Asked question = ask(asked.get(i), seed);
			int others = question.options().size() - 1;
			boolean knows = random.nextDouble() < level.right();
			int choice = knows ? question.right() : (question.right() + 1 + random.nextInt(others)) % (others + 1);
			answers.put(i, new Reply(choice, random.nextInt(level.fastestMs(), level.slowestMs())));
		}
		return answers;
	}
}
