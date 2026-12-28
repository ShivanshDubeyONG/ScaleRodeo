package game.play;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

import game.engine.Balance;
import game.engine.Balance.Arena;
import game.engine.Design;
import game.play.Verdict.Outcome;
import game.problem.Mode;
import tools.jackson.databind.json.JsonMapper;

/**
 * The casual_match table, with Casual and Ranked matches. PostgreSQL's clock decides what is in time, and every change to a match is one statement that
 * checks and writes together, so two requests at once cannot both get the last test or both end the match.
 */
@Repository
class Matches {

	/**
	 * @param toPickMs until picking starts, 0 or less once it has. Null in a match without picking
	 * @param toBuildMs until building starts, 0 or less once it has
	 * @param toEndMs until the time is up, 0 or less once it is
	 * @param design what the player submitted, null if nothing yet or nothing in time
	 * @param outcome null while the match is going on
	 * @param arena null in Casual
	 * @param picks components the player has picked so far, null if none
	 * @param rating the player's when the match began, null in Casual
	 * @param opponentRating null in Casual
	 */
	record Match(UUID id, UUID guestId, Mode mode, Integer arena, String caseId, long seed, Long toPickMs, long toBuildMs, long toEndMs,
			int buildSeconds, String picks, int testsLeft,
			String opponent, String opponentDesign, int opponentScore, int opponentCost, String design, Integer score, Integer cost,
			String outcome, Integer rating, Integer opponentRating, int ratingChange) {

		boolean isOver() {
			return outcome != null;
		}

		boolean hasPicking() {
			return toPickMs != null;
		}
	}

	private final JdbcClient db;

	private final JsonMapper json;

	private final Balance.Casual rules;

	private final Balance.Ranked ranked;

	Matches(JdbcClient db, JsonMapper json, Balance balance) {
		this.db = db;
		this.json = json;
		this.rules = balance.casual();
		this.ranked = balance.ranked();
	}

	/** A match that is going on. */
	record Open(UUID match, Mode mode) {
	}

	/** The match this player is in, if any. There is one at a time over both modes, because the clock runs on. */
	Optional<Open> open(UUID guest) {
		return latestOpen(guest).filter(open -> !endIfTooLate(guest, open.match()));
	}

	private Optional<Open> latestOpen(UUID guest) {
		return db.sql("select id as match, mode from casual_match where guest_id = ? and outcome is null")
			.param(guest)
			.query(Open.class)
			.optional();
	}

	/** A match that ended while its player was away. */
	record Missed(UUID id, String opponent) {
	}

	/** This player's last match in this mode, if the time ran out on it. A newer match takes its place. */
	Optional<Missed> missed(UUID guest, Mode mode) {
		return db.sql("""
				select id, opponent from (select * from casual_match where guest_id = ? and mode = ? order by build_at desc limit 1) as latest
				where outcome is not null and design is null""").params(guest, mode.name()).query(Missed.class).optional();
	}

	/** A design that a player submitted in a Ranked match, and the rating they had then. */
	record Saved(UUID match, String name, String design, int rating) {
	}

	/** Designs of other players for this case, closest rating first. Nobody meets the same one twice. */
	List<Saved> saved(UUID guest, String caseId, int rating) {
		return db.sql("""
				select played.id as match, account.name, played.design, played.rating
				from casual_match played join account on account.guest_id = played.guest_id
				where played.mode = 'RANKED' and played.case_id = ? and played.guest_id <> ? and played.design is not null
				    and abs(played.rating - ?) <= ?
				    and not exists (select 1 from casual_match mine where mine.guest_id = ? and mine.saved_from = played.id)
				order by abs(played.rating - ?), played.finished_at desc limit 10""")
			.params(caseId, guest, rating, ranked.savedWithin(), guest, rating)
			.query(Saved.class)
			.list();
	}

	/**
	 * @param rating null in Casual
	 * @param botTries null if it is not a bot
	 * @param savedFrom the match this design was played in, null for a bot
	 */
	record Rival(String name, Integer rating, Design design, int score, int cost, Integer botTries, UUID savedFrom) {
	}

	/**
	 * Starts a match, unless this player is in one already. Then that one goes on.
	 *
	 * @param rating the player's, null in Casual
	 * @param arena null in Casual
	 */
	Open start(UUID guest, Mode mode, String caseId, long seed, Integer rating, Arena arena, Rival rival) {
		Integer pickAfter = arena == null || arena.picks() == 0 ? null : rules.readSeconds();
		int buildAfter = rules.readSeconds() + (pickAfter == null ? 0 : ranked.pickSeconds());
		int buildSeconds = arena == null ? rules.buildSeconds() : arena.buildSeconds();
		db.sql("""
				insert into casual_match (id, guest_id, case_id, seed, pick_at, build_at, ends_at, tests_left, opponent, opponent_design,
				    opponent_score, opponent_cost, bot_tries, mode, rating, arena, opponent_rating, saved_from)
				values (?, ?, ?, ?, now() + make_interval(secs => ?::int), now() + make_interval(secs => ?), now() + make_interval(secs => ?),
				    ?, ?, ?::jsonb, ?, ?, ?, ?, ?, ?, ?, ?)
				on conflict (guest_id) where outcome is null do nothing""")
			.params(UUID.randomUUID(), guest, caseId, seed, pickAfter, buildAfter, buildAfter + buildSeconds, rules.tests(),
					rival.name(), json.writeValueAsString(rival.design()), rival.score(), rival.cost(), rival.botTries(), mode.name(),
					rating, arena == null ? null : arena.number(), rival.rating(), rival.savedFrom())
			.update();
		return latestOpen(guest).orElseThrow();
	}

	/** Only a player's own match, so an id from somewhere else finds nothing. */
	Optional<Match> find(UUID guest, UUID id) {
		endIfTooLate(guest, id);
		return read(guest, id);
	}

	private Optional<Match> read(UUID guest, UUID id) {
		return db.sql("""
				select id, guest_id, mode, case when mode = 'RANKED' then coalesce(arena, 1) end as arena, case_id, seed, picks,
				    (extract(epoch from pick_at - now()) * 1000)::bigint as to_pick_ms,
				    extract(epoch from ends_at - build_at)::int as build_seconds, tests_left, opponent, opponent_design, opponent_score, opponent_cost, design,
				    score, cost, outcome, rating, opponent_rating, rating_change, (extract(epoch from build_at - now()) * 1000)::bigint as to_build_ms,
				    (extract(epoch from ends_at - now()) * 1000)::bigint as to_end_ms
				from casual_match where id = ? and guest_id = ?""").params(id, guest).query(Match.class).optional();
	}

	/** Keeps what the player has picked so far. False if it is not the time to pick. */
	boolean pick(Match match, List<String> picks) {
		return db.sql("update casual_match set picks = ?::jsonb where id = ? and outcome is null and now() >= pick_at and now() < build_at")
			.params(json.writeValueAsString(picks), match.id())
			.update() == 1;
	}

	/** Takes one of the tests that are left. False if there is none, or it is not the time to build. */
	boolean takeTest(Match match) {
		return db.sql("""
				update casual_match set tests_left = tests_left - 1
				where id = ? and outcome is null and tests_left > 0 and now() >= build_at and now() < ends_at""")
			.param(match.id())
			.update() == 1;
	}

	/**
	 * Ends the match with what the player submitted. False if it was over already, or it is not the time to build. The rating
	 * changes in the same statement, so sending a design again changes nothing.
	 */
	boolean finish(Match match, Design design, int score, int cost, Outcome outcome) {
		return db.sql("""
				update casual_match set design = ?::jsonb, score = ?, cost = ?, outcome = ?, skill_change = ?, rating_change = ?,
				    finished_at = now()
				where id = ? and outcome is null and now() >= build_at and now() < ends_at""")
			.params(json.writeValueAsString(design), score, cost, outcome.name(), skillChange(match, outcome), ratingChange(match, outcome),
					match.id())
			.update() == 1;
	}

	/** Nothing runs in the background: a match that ran out of time is lost the next time anyone looks at it. */
	private boolean endIfTooLate(UUID guest, UUID id) {
		Optional<Match> late = read(guest, id).filter(match -> !match.isOver() && match.toEndMs() <= 0);
		late.ifPresent(match -> db.sql("""
				update casual_match set outcome = ?, skill_change = ?, rating_change = ?, finished_at = ends_at
				where id = ? and outcome is null and now() >= ends_at""")
			.params(Outcome.LOSS.name(), skillChange(match, Outcome.LOSS), ratingChange(match, Outcome.LOSS), id)
			.update());
		return late.isPresent();
	}

	int rating(UUID guest) {
		return ranked.startRating()
				+ db.sql("select coalesce(sum(rating_change), 0) from casual_match where guest_id = ?").param(guest).query(Integer.class).single();
	}

	/** The arena this player's next match is in. It depends on the last one, because leaving an arena takes more than falling below its line. */
	Arena arena(UUID guest) {
		int last = db.sql("select coalesce(arena, 1) from casual_match where guest_id = ? and mode = 'RANKED' order by build_at desc limit 1")
			.param(guest)
			.query(Integer.class)
			.optional()
			.orElse(1);
		return ranked.arenaAt(last, rating(guest));
	}

	private int ratingChange(Match match, Outcome outcome) {
		if (match.mode() != Mode.RANKED) {
			return 0;
		}
		// This one is still open, or the statement that uses the number does nothing.
		int before = played(match.guestId(), Mode.RANKED) - 1;
		return Rating.change(match.rating(), match.opponentRating(), outcome, before, ranked.arena(match.arena()), ranked);
	}

	/** Never sent to the browser. */
	int skill(UUID guest) {
		return rules.startSkill()
				+ db.sql("select coalesce(sum(skill_change), 0) from casual_match where guest_id = ?").param(guest).query(Integer.class).single();
	}

	private int skillChange(Match match, Outcome outcome) {
		if (match.mode() != Mode.CASUAL) {
			return 0;
		}
		int skill = skill(match.guestId());
		int step = switch (outcome) {
			case WIN -> rules.skillStep();
			case LOSS -> -rules.skillStep();
			case DRAW -> 0;
		};
		return Math.clamp(skill + step, 0, rules.mostSkill()) - skill;
	}

	int played(UUID guest, Mode mode) {
		return db.sql("select count(*) from casual_match where guest_id = ? and mode = ?")
			.params(guest, mode.name())
			.query(Integer.class)
			.single();
	}

	/** The cases this player has had in this mode, the one from longest ago first. */
	List<String> playedCases(UUID guest, Mode mode) {
		return db.sql("select case_id from casual_match where guest_id = ? and mode = ? group by case_id order by max(build_at)")
			.params(guest, mode.name())
			.query(String.class)
			.list();
	}

	int casualWins(UUID guest) {
		return db.sql("select count(*) from casual_match where guest_id = ? and mode = 'CASUAL' and outcome = 'WIN'")
			.param(guest)
			.query(Integer.class)
			.single();
	}

	/** Which Casual win of this player's this match was, 1 for the first. */
	int casualWinNumber(Match match) {
		return db.sql("""
				select count(*) from casual_match where guest_id = ? and mode = 'CASUAL' and outcome = 'WIN'
				and finished_at <= (select finished_at from casual_match where id = ?)""")
			.params(match.guestId(), match.id())
			.query(Integer.class)
			.single();
	}
}
