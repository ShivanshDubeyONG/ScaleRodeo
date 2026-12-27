package game.play;

import java.util.Optional;
import java.util.UUID;

import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

import game.engine.Balance;
import game.engine.Design;
import game.play.Verdict.Outcome;
import tools.jackson.databind.json.JsonMapper;

/**
 * The casual_match table. PostgreSQL's clock decides what is in time, and every change to a match is one statement that
 * checks and writes together, so two requests at once cannot both get the last test or both end the match.
 */
@Repository
class Matches {

	/**
	 * @param toBuildMs until building starts, 0 or less once it has
	 * @param toEndMs until the time is up, 0 or less once it is
	 * @param design what the player submitted, null if nothing yet or nothing in time
	 * @param outcome null while the match is going on
	 */
	record Match(UUID id, UUID guestId, String caseId, long seed, long toBuildMs, long toEndMs, int testsLeft, String opponent,
			String opponentDesign, int opponentScore, int opponentCost, String design, Integer score, Integer cost,
			String outcome) {

		boolean isOver() {
			return outcome != null;
		}
	}

	private final JdbcClient db;

	private final JsonMapper json;

	private final Balance.Casual rules;

	Matches(JdbcClient db, JsonMapper json, Balance balance) {
		this.db = db;
		this.json = json;
		this.rules = balance.casual();
	}

	/** The match this player is in, if any. */
	Optional<UUID> open(UUID guest) {
		Optional<UUID> open = db.sql("select id from casual_match where guest_id = ? and outcome is null")
			.param(guest)
			.query(UUID.class)
			.optional();
		return open.filter(id -> !endIfTooLate(guest, id));
	}

	/** A match that ended while its player was away. */
	record Missed(UUID id, String opponent) {
	}

	/** This player's last match, if the time ran out on it. A newer match takes its place. */
	Optional<Missed> missed(UUID guest) {
		return db.sql("""
				select id, opponent from (select * from casual_match where guest_id = ? order by build_at desc limit 1) as latest
				where outcome is not null and design is null""").param(guest).query(Missed.class).optional();
	}

	/** Starts a match, unless this player is in one already. Then that one goes on. */
	UUID start(UUID guest, String caseId, long seed, String opponent, Design design, int score, int cost, int botTries) {
		db.sql("""
				insert into casual_match (id, guest_id, case_id, seed, build_at, ends_at, tests_left, opponent, opponent_design,
				    opponent_score, opponent_cost, bot_tries)
				values (?, ?, ?, ?, now() + make_interval(secs => ?), now() + make_interval(secs => ?), ?, ?, ?::jsonb, ?, ?, ?)
				on conflict (guest_id) where outcome is null do nothing""")
			.params(UUID.randomUUID(), guest, caseId, seed, rules.readSeconds(), rules.readSeconds() + rules.buildSeconds(),
					rules.tests(), opponent, json.writeValueAsString(design), score, cost, botTries)
			.update();
		return db.sql("select id from casual_match where guest_id = ? and outcome is null").param(guest).query(UUID.class).single();
	}

	/** Only a player's own match, so an id from somewhere else finds nothing. */
	Optional<Match> find(UUID guest, UUID id) {
		endIfTooLate(guest, id);
		return db.sql("""
				select id, guest_id, case_id, seed, tests_left, opponent, opponent_design, opponent_score, opponent_cost, design,
				    score, cost, outcome, (extract(epoch from build_at - now()) * 1000)::bigint as to_build_ms,
				    (extract(epoch from ends_at - now()) * 1000)::bigint as to_end_ms
				from casual_match where id = ? and guest_id = ?""").params(id, guest).query(Match.class).optional();
	}

	/** Takes one of the tests that are left. False if there is none, or it is not the time to build. */
	boolean takeTest(Match match) {
		return db.sql("""
				update casual_match set tests_left = tests_left - 1
				where id = ? and outcome is null and tests_left > 0 and now() >= build_at and now() < ends_at""")
			.param(match.id())
			.update() == 1;
	}

	/** Ends the match with what the player submitted. False if it was over already, or it is not the time to build. */
	boolean finish(Match match, Design design, int score, int cost, Outcome outcome) {
		return db.sql("""
				update casual_match set design = ?::jsonb, score = ?, cost = ?, outcome = ?, skill_change = ?, finished_at = now()
				where id = ? and outcome is null and now() >= build_at and now() < ends_at""")
			.params(json.writeValueAsString(design), score, cost, outcome.name(), skillChange(match.guestId(), outcome), match.id())
			.update() == 1;
	}

	/** Nothing runs in the background: a match that ran out of time is lost the next time anyone looks at it. */
	private boolean endIfTooLate(UUID guest, UUID id) {
		return db.sql("""
				update casual_match set outcome = ?, skill_change = ?, finished_at = ends_at
				where id = ? and guest_id = ? and outcome is null and now() >= ends_at""")
			.params(Outcome.LOSS.name(), skillChange(guest, Outcome.LOSS), id, guest)
			.update() == 1;
	}

	/** Never sent to the browser. */
	int skill(UUID guest) {
		return rules.startSkill()
				+ db.sql("select coalesce(sum(skill_change), 0) from casual_match where guest_id = ?").param(guest).query(Integer.class).single();
	}

	private int skillChange(UUID guest, Outcome outcome) {
		int skill = skill(guest);
		int step = switch (outcome) {
			case WIN -> rules.skillStep();
			case LOSS -> -rules.skillStep();
			case DRAW -> 0;
		};
		return Math.clamp(skill + step, 0, rules.mostSkill()) - skill;
	}

	int played(UUID guest) {
		return db.sql("select count(*) from casual_match where guest_id = ?").param(guest).query(Integer.class).single();
	}

	int wins(UUID guest) {
		return db.sql("select count(*) from casual_match where guest_id = ? and outcome = 'WIN'").param(guest).query(Integer.class).single();
	}

	/** Which win of this player's this match was, 1 for the first. */
	int winNumber(Match match) {
		return db.sql("""
				select count(*) from casual_match where guest_id = ? and outcome = 'WIN'
				and finished_at <= (select finished_at from casual_match where id = ?)""")
			.params(match.guestId(), match.id())
			.query(Integer.class)
			.single();
	}
}
