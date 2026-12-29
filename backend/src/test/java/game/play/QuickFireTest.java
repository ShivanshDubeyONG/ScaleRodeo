package game.play;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.stream.IntStream;

import org.junit.jupiter.api.Test;
import org.springframework.core.io.ClassPathResource;

import game.engine.Balance;
import game.engine.Balance.QuickLevel;
import game.play.QuickFire.Reply;
import game.play.QuickFire.Asked;
import game.play.QuickFire.Point;
import game.play.QuickFire.Question;
import game.play.QuickFire.Step;
import tools.jackson.databind.json.JsonMapper;

/** The quick-fire rules, and the bank of questions. */
class QuickFireTest {

	private final QuickFire quickFire = new QuickFire(read("balance.json", Balance.class).quick(), List.of(read("quick-fire.json", Question[].class)));

	private static <T> T read(String file, Class<T> type) {
		try {
			return JsonMapper.shared().readValue(new ClassPathResource(file).getContentAsByteArray(), type);
		}
		catch (java.io.IOException missing) {
			throw new IllegalStateException(missing);
		}
	}

	@Test
	void everyQuestionCanBeAsked() {
		assertThat(quickFire.questions()).hasSizeGreaterThanOrEqualTo(30).extracting(Question::id).doesNotHaveDuplicates();
		assertThat(quickFire.questions()).allSatisfy(question -> {
			assertThat(question.wrong()).hasSize(3).doesNotHaveDuplicates().doesNotContain(question.right());
			assertThat(question.question()).hasSizeLessThanOrEqualTo(110);
			assertThat(question.why()).isNotBlank().hasSizeLessThanOrEqualTo(110);
			assertThat(quickFire.ask(question.id(), 5).options()).hasSize(4).contains(question.right());
		});
	}

	@Test
	void theSeedDecidesTheQuestionsAndTheOrderOfTheAnswers() {
		assertThat(quickFire.draw(7)).hasSize(3).doesNotHaveDuplicates().isEqualTo(quickFire.draw(7));
		assertThat(IntStream.range(0, 50).mapToObj(quickFire::draw).distinct().count()).isGreaterThan(40);
		assertThat(IntStream.range(0, 50).map(seed -> quickFire.ask("p99", seed).right()).distinct().count()).isEqualTo(4);
	}

	@Test
	void eachQuestionIsOpenForItsTimeAndThenShown() {
		assertThat(quickFire.step(0)).isEqualTo(new Step(-1, false, 6000));
		assertThat(quickFire.step(5999)).isEqualTo(new Step(-1, false, 1));
		assertThat(quickFire.step(6000)).isEqualTo(new Step(0, true, 15_000));
		assertThat(quickFire.step(20_999)).isEqualTo(new Step(0, true, 1));
		assertThat(quickFire.step(21_000)).isEqualTo(new Step(0, false, 5000));
		assertThat(quickFire.step(26_000)).isEqualTo(new Step(1, true, 15_000));
		assertThat(quickFire.step(65_999)).isEqualTo(new Step(2, false, 1));
		assertThat(quickFire.totalMs()).isEqualTo(66_000);
		assertThat(quickFire.step(99_000)).isEqualTo(new Step(2, false, 0));
	}

	@Test
	void theOnlyRightAnswerOrTheFasterOneGetsThePoint() {
		Reply right = new Reply(2, 4000);
		Reply wrong = new Reply(1, 1000);
		assertThat(QuickFire.point(2, right, wrong)).isEqualTo(Point.YOU);
		assertThat(QuickFire.point(2, wrong, right)).isEqualTo(Point.THEM);
		assertThat(QuickFire.point(2, right, null)).isEqualTo(Point.YOU);
		assertThat(QuickFire.point(2, null, right)).isEqualTo(Point.THEM);
		assertThat(QuickFire.point(2, right, new Reply(2, 4001))).isEqualTo(Point.YOU);
		assertThat(QuickFire.point(2, right, new Reply(2, 3999))).isEqualTo(Point.THEM);
		assertThat(QuickFire.point(2, right, right)).isEqualTo(Point.NOBODY);
		assertThat(QuickFire.point(2, wrong, null)).isEqualTo(Point.NOBODY);
		assertThat(QuickFire.point(2, null, null)).isEqualTo(Point.NOBODY);
	}

	@Test
	void theLeadIsTheSameFromBothSides() {
		List<String> asked = quickFire.draw(3);
		Map<Integer, Reply> all = quickFire.bot(asked, 3, new QuickLevel(0, 1, 100, 200));
		Map<Integer, Reply> none = Map.of();
		assertThat(quickFire.lead(asked, 3, all, none)).isEqualTo(3);
		assertThat(quickFire.lead(asked, 3, none, all)).isEqualTo(-3);
		assertThat(quickFire.lead(asked, 3, all, all)).isZero();
	}

	@Test
	void aBotAnswersInTimeAndIsRightAsOftenAsItsLevelSays() {
		for (List<QuickLevel> levels : List.of(quickFire.rules().casual(), quickFire.rules().ranked())) {
			assertThat(levels).extracting(QuickLevel::right).isSorted();
			for (QuickLevel level : levels) {
				int right = 0;
				for (long seed = 0; seed < 2000; seed++) {
					List<String> asked = quickFire.draw(seed);
					Map<Integer, Reply> answers = quickFire.bot(asked, seed, level);
					assertThat(answers).hasSize(3);
					for (var answer : answers.entrySet()) {
						Asked question = quickFire.ask(asked.get(answer.getKey()), seed);
						assertThat(answer.getValue().choice()).isBetween(0, 3);
						assertThat(answer.getValue().ms()).isBetween(level.fastestMs(), level.slowestMs()).isLessThan(15_000);
						right += answer.getValue().choice() == question.right() ? 1 : 0;
					}
				}
				assertThat(right / 6000.0).isBetween(level.right() - 0.03, level.right() + 0.03);
			}
		}
		assertThat(new HashSet<>(quickFire.draw(1))).hasSize(3);
	}
}
