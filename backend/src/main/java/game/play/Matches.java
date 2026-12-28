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
	 * @param savedFrom the match the opponent's design was played in, null for a bot
	 */
	record Match(UUID id, UUID guestId, Mode mode, Integer arena, String caseId, long seed, Long toPickMs, long toBuildMs, long toEndMs,
			int buildSeconds, String picks, int testsLeft,
			String opponent, String opponentDesign, int opponentScore, int opponentCost, String design, Integer score, Integer cost,
			String outcome, Integer rating, Integer opponentRating, int ratingChange, UUID savedFrom) {

		boolean isOver() {
			return outcome != null;
		}

		boolean hasPicking() {
			return toPickMs != null;
		}

		/** Played against the design of whoever sent the link. */
		boolean isChallenge() {
			return mode == Mode.CASUAL && savedFrom != null;
		}

		/** A challenge moves no skill and earns no badge or crate, or two friends could hand them to each other. */
		boolean countsForCasual() {
			return mode == Mode.CASUAL && savedFrom == null;
		}
	}

	private final JdbcClient db;

	private final JsonMapper json;

	private final Balance.Casual rules;

	private final Balance.Ranked ranked;

	private final Balance.Social social;

	Matches(JdbcClient db, JsonMapper json, Balance balance) {
		this.db = db;
		this.json = json;
		this.rules = balance.casual();
		this.ranked = balance.ranked();
		this.social = balance.social();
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
				    score, cost, outcome, rating, opponent_rating, rating_change, saved_from, (extract(epoch from build_at - now()) * 1000)::bigint as to_build_ms,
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
	 * changes in the same statement, and a first win earns its Supply Crate there, so sending a design again changes nothing.
	 */
	boolean finish(Match match, Design design, int score, int cost, Outcome outcome) {
		return db.sql("""
				with ended as (
				    update casual_match set design = ?::jsonb, score = ?, cost = ?, outcome = ?, skill_change = ?, rating_change = ?,
				        finished_at = now()
				    where id = ? and outcome is null and now() >= build_at and now() < ends_at
				    returning id, guest_id
				), earned as (
				    insert into supply_crate (guest_id, match_id) select guest_id, id from ended where ?
				    on conflict (guest_id) do nothing
				)
				select count(*) from ended""")
			.params(json.writeValueAsString(design), score, cost, outcome.name(), skillChange(match, outcome), ratingChange(match, outcome),
					match.id(), outcome == Outcome.WIN && !match.isChallenge())
			.query(Integer.class)
			.single() == 1;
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

	/** Whether this player has finished a Ranked match. Before that a rating says nothing. */
	boolean hasRating(UUID guest) {
		return db.sql("select exists (select 1 from casual_match where guest_id = ? and mode = 'RANKED' and outcome is not null)")
			.param(guest)
			.query(Boolean.class)
			.single();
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
		if (!match.countsForCasual()) {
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
		return db.sql("select count(*) from casual_match where guest_id = ? and mode = 'CASUAL' and outcome = 'WIN' and saved_from is null")
			.param(guest)
			.query(Integer.class)
			.single();
	}

	/** Which Casual win of this player's this match was, 1 for the first. */
	int casualWinNumber(Match match) {
		return db.sql("""
				select count(*) from casual_match where guest_id = ? and mode = 'CASUAL' and outcome = 'WIN' and saved_from is null
				and finished_at <= (select finished_at from casual_match where id = ?)""")
			.params(match.guestId(), match.id())
			.query(Integer.class)
			.single();
	}

	/** A finished Casual match, as the challenge it can be for someone else. The name is null for a guest. */
	record Shared(UUID match, UUID guestId, String name, String caseId, long seed, String design) {
	}

	Optional<Shared> shared(UUID match) {
		return db.sql("""
				select played.id as match, played.guest_id, account.name, played.case_id, played.seed, played.design
				from casual_match played left join account on account.guest_id = played.guest_id
				where played.id = ? and played.mode = 'CASUAL' and played.design is not null""")
			.param(match)
			.query(Shared.class)
			.optional();
	}

	/** The match in which this player took up this challenge. */
	Optional<UUID> answer(UUID guest, UUID challenge) {
		return db.sql("select id from casual_match where guest_id = ? and mode = 'CASUAL' and saved_from = ? limit 1")
			.params(guest, challenge)
			.query(UUID.class)
			.optional();
	}

	/**
	 * How it went for someone who took up a challenge.
	 *
	 * @param name null for a guest
	 * @param score null if they submitted nothing in time
	 */
	record Answer(String name, Outcome outcome, Integer score) {
	}

	/** Latest first. */
	List<Answer> answers(UUID challenge) {
		return db.sql("""
				select account.name, played.outcome, played.score
				from casual_match played left join account on account.guest_id = played.guest_id
				where played.mode = 'CASUAL' and played.saved_from = ? and played.outcome is not null
				order by played.finished_at desc limit ?""").params(challenge, social.recentMatches()).query(Answer.class).list();
	}

	/** @param score null if nothing was submitted in time */
	record Recent(UUID id, Mode mode, String opponent, Outcome outcome, Integer score, int opponentScore, int ratingChange) {
	}

	/** Matches that are over, latest first. */
	List<Recent> recent(UUID guest) {
		return db.sql("""
				select id, mode, opponent, outcome, score, opponent_score, rating_change
				from casual_match where guest_id = ? and outcome is not null order by finished_at desc limit ?""")
			.params(guest, social.recentMatches())
			.query(Recent.class)
			.list();
	}

	/** Players with the same rating share a place. */
	record Row(int place, String name, int rating, boolean you) {
	}

	/**
	 * The best ratings, and this player's own wherever it is. Only players who finished a Ranked match have one. Bots have no
	 * account, so they are never here.
	 */
	List<Row> board(Board board, UUID guest) {
		// Or a player who is losing could stay up there by not coming back.
		db.sql("select id, guest_id from casual_match where mode = 'RANKED' and outcome is null and ends_at <= now()")
			.query(Late.class)
			.list()
			.forEach(late -> endIfTooLate(late.guestId(), late.id()));
		String who = switch (board) {
			case GLOBAL -> "not account.hidden";
			case FRIENDS -> """
					(account.guest_id = :me or exists (select 1 from friend where accepted
					    and least(from_id, to_id) = least(account.guest_id, :me) and greatest(from_id, to_id) = greatest(account.guest_id, :me)))""";
			case COLLEGE -> "not account.hidden and account.college = (select college from account where guest_id = :me)";
		};
		return db.sql("""
				with rated as (
				    select account.guest_id, account.name, :start + sum(played.rating_change)::int as rating
				    from account join casual_match played on played.guest_id = account.guest_id
				    where played.mode = 'RANKED' and played.outcome is not null and\s""" + who + """

				    group by account.guest_id
				), placed as (
				    select *, rank() over (order by rating desc) as place, row_number() over (order by rating desc, lower(name)) as line from rated
				)
				select place, name, rating, guest_id = :me as you from placed where line <= :most or guest_id = :me order by line""")
			.param("me", guest)
			.param("start", ranked.startRating())
			.param("most", social.boardRows())
			.query(Row.class)
			.list();
	}

	private record Late(UUID id, UUID guestId) {
	}
}
