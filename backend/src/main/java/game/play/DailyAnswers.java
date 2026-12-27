package game.play;

import java.time.LocalDate;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

/** The daily_answer table. Its key is the account and the date, so PostgreSQL itself refuses a second answer. */
@Repository
class DailyAnswers {

	/** @param choice place of the fix in the puzzle's list, from 0 */
	record DailyAnswer(LocalDate day, String puzzleId, int choice, boolean solved) {
	}

	private final JdbcClient db;

	DailyAnswers(JdbcClient db) {
		this.db = db;
	}

	Optional<DailyAnswer> find(UUID account, LocalDate day) {
		return db.sql("select day, puzzle_id, choice, solved from daily_answer where guest_id = ? and day = ?")
			.params(account, day)
			.query(DailyAnswer.class)
			.optional();
	}

	/** False if this account has answered on that day already, also when both answers come at once. */
	boolean save(UUID account, DailyAnswer answer) {
		return db.sql("""
				insert into daily_answer (guest_id, day, puzzle_id, choice, solved) values (?, ?, ?, ?, ?)
				on conflict (guest_id, day) do nothing""")
			.params(account, answer.day(), answer.puzzleId(), answer.choice(), answer.solved())
			.update() == 1;
	}

	/** Days solved in a row up to today. Until today is answered, a streak that ran up to yesterday still stands. */
	int streak(UUID account, LocalDate today) {
		List<LocalDate> solved = db.sql("select day from daily_answer where guest_id = ? and solved and day <= ? order by day desc")
			.params(account, today)
			.query(LocalDate.class)
			.list();
		LocalDate next = find(account, today).isPresent() ? today : today.minusDays(1);
		int days = 0;
		while (days < solved.size() && solved.get(days).equals(next)) {
			days++;
			next = next.minusDays(1);
		}
		return days;
	}
}
