package game.play;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.TreeMap;
import java.util.UUID;

import org.springframework.dao.DuplicateKeyException;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

import game.engine.Attacks.Attack;
import game.engine.Balance;
import game.engine.Balance.Arena;
import game.engine.Design;
import game.play.QuickFire.Reply;
import game.play.Verdict.Outcome;
import game.play.Verdict.Reason;
import game.problem.Mode;
import tools.jackson.databind.json.JsonMapper;

/**
 * The casual_match table, with Casual and Ranked matches. PostgreSQL's clock decides what is in time, and every change to a match is one statement that
 * checks and writes together, so two requests at once cannot both get the last test or both end the match. {@link Referee} decides when a match moves on.
 */
@Repository
class Matches {

	/** Who the opponent is. Never sent to the browser. */
	enum Kind {
		LIVE, SAVED, BOT, CHALLENGE
	}

	/**
	 * @param rivalMatch the other player's side of a live match, null in any other
	 * @param homeArena where the player belongs, which is higher than {@code arena} if a live opponent was from a lower one. Null in Casual
	 * @param toPickMs until picking starts, 0 or less once it has. Null in a match without picking
	 * @param toBuildMs until building starts, 0 or less once it has
	 * @param toEndMs until the time is up, 0 or less once it is
	 * @param design what the player submitted, null if nothing yet or nothing in time
	 * @param opponentDesign null in a live match until the player may see it, like the score and the cost
	 * @param outcome null while the match is going on
	 * @param reason what decided it, null in matches from before Phase 4
	 * @param goneMs since when this player has no connection, null if they have one
	 * @param quickMs since quick-fire began, null if there is none
	 * @param questions what quick-fire asks, by id, like {@code answers} and {@code opponentAnswers} null without it
	 * @param opponentAnswers null in a live match until it is over
	 * @param attackMs since the attack phase began, null if there is none
	 * @param attacks what this player does to the other design, null if nothing yet
	 * @param attacksReady whether the player is done choosing them
	 * @param opponentAttacks null in a live match until they run
	 * @param attacked whether the attacks have run, and so whether they are part of both scores
	 * @param arena null in Casual
	 * @param picks components the player has picked so far, null if none
	 * @param rating the player's when the match began, null in Casual
	 * @param opponentRating null in Casual
	 * @param savedFrom the match the opponent's design was played in, null for a bot
	 */
	record Match(UUID id, UUID guestId, Mode mode, Kind kind, UUID rivalMatch, Integer arena, Integer homeArena, String caseId, long seed, Long toPickMs, long toBuildMs, long toEndMs,
			int buildSeconds, String picks, int testsLeft,
			String opponent, String opponentDesign, Integer opponentScore, Integer opponentCost, String design, Integer score, Integer cost,
			String outcome, String reason, Integer rating, Integer opponentRating, int ratingChange, UUID savedFrom, Long goneMs,
			Long quickMs, String questions, String answers, String opponentAnswers,
			Long attackMs, String attacks, boolean attacksReady, String opponentAttacks, boolean attacked) {

		boolean isOver() {
			return outcome != null;
		}

		boolean hasPicking() {
			return toPickMs != null;
		}

		/** Played against the design of whoever sent the link. */
		boolean isChallenge() {
			return kind == Kind.CHALLENGE;
		}

		boolean isQuick() {
			return quickMs != null;
		}

		/** Whether the players are choosing their attacks now. */
		boolean isAttacking() {
			return attackMs != null && !attacked && !isOver();
		}

		boolean isLive() {
			return kind == Kind.LIVE;
		}

		/** A challenge moves no skill and earns no badge or crate, or two friends could hand them to each other. */
		boolean countsForCasual() {
			return mode == Mode.CASUAL && !isChallenge();
		}
	}

	private final JdbcClient db;

	private final JsonMapper json;

	private final Balance.Casual rules;

	private final Balance.Ranked ranked;

	private final Balance.Live live;

	private final Balance.Social social;

	Matches(JdbcClient db, JsonMapper json, Balance balance) {
		this.db = db;
		this.json = json;
		this.rules = balance.casual();
		this.ranked = balance.ranked();
		this.live = balance.live();
		this.social = balance.social();
	}

	/** A match that is going on. */
	record Open(UUID match, Mode mode) {
	}

	/** Also one whose time is up already. {@link Referee#open} looks at the clock first. */
	Optional<Open> latestOpen(UUID guest) {
		return db.sql("select id as match, mode from casual_match where guest_id = ? and outcome is null")
			.param(guest)
			.query(Open.class)
			.optional();
	}

	/**
	 * A match that ended while its player was away.
	 *
	 * @param reason null in matches from before Phase 4, and then it was the time
	 */
	record Missed(UUID id, String opponent, Reason reason) {
	}

	/** This player's last match in this mode, if it was lost by being away. A newer match takes its place. */
	Optional<Missed> missed(UUID guest, Mode mode) {
		return db.sql("""
				select id, opponent, reason
				from (select * from casual_match where guest_id = ? and mode = ? order by build_at desc limit 1) as latest
				where outcome = 'LOSS' and (design is null or reason in ('LEFT', 'BOTH_LEFT'))""").params(guest, mode.name()).query(Missed.class).optional();
	}

	/**
	 * A design that a player submitted in a finished match.
	 *
	 * @param name null for a guest
	 * @param rating what they had then, null in Casual
	 */
	record Saved(UUID match, String name, String design, Integer rating) {
	}

	/**
	 * Designs of other players for this case, from those who were most like this one. Nobody meets the same one twice.
	 *
	 * @param strength this player's rating, or hidden skill in Casual
	 */
	List<Saved> saved(UUID guest, Mode mode, String caseId, int strength) {
		String theirs = mode == Mode.RANKED ? "played.rating" : """
				(:start + (select coalesce(sum(earlier.skill_change), 0) from casual_match earlier
				    where earlier.guest_id = played.guest_id and earlier.finished_at < played.finished_at))""";
		return db.sql("""
				select match, name, design, rating from (
				    select played.id as match, played.guest_id, account.name, played.design, played.rating, played.finished_at,\s""" + theirs + """
				 as strength
				    from casual_match played left join account on account.guest_id = played.guest_id
				    where played.mode = :mode and played.case_id = :case and played.guest_id <> :me and played.design is not null
				        and played.outcome is not null and played.kind <> 'CHALLENGE'
				) as other
				where abs(strength - :mine) <= :within
				    and not exists (select 1 from casual_match mine where mine.guest_id = :me and mine.saved_from = other.match)
				    and not exists (select 1 from casual_match mine join casual_match theirs on theirs.id = mine.rival_match
				        where mine.guest_id = :me and theirs.id = other.match)
				order by abs(strength - :mine), finished_at desc limit 10""")
			.param("start", rules.startSkill())
			.param("mode", mode.name())
			.param("case", caseId)
			.param("me", guest)
			.param("mine", strength)
			.param("within", mode == Mode.RANKED ? ranked.savedWithin() : live.savedSkillWithin())
			.query(Saved.class)
			.list();
	}

	/**
	 * @param rating null in Casual
	 * @param botTries null if it is not a bot
	 * @param savedFrom the match this design was played in, null for a bot
	 */
	record Rival(Kind kind, String name, Integer rating, Design design, int score, int cost, Integer botTries, UUID savedFrom) {
	}

	/**
	 * Starts a match, unless this player is in one already. Then that one goes on.
	 *
	 * @param rating the player's, null in Casual
	 * @param arena null in Casual
	 */
	Open start(UUID guest, Mode mode, String caseId, long seed, Integer rating, Arena arena, Rival rival) {
		Times times = times(arena);
		db.sql("""
				insert into casual_match (id, guest_id, case_id, seed, pick_at, build_at, ends_at, tests_left, opponent, opponent_design,
				    opponent_score, opponent_cost, bot_tries, mode, rating, arena, opponent_rating, saved_from, kind)
				values (?, ?, ?, ?, now() + make_interval(secs => ?::int), now() + make_interval(secs => ?), now() + make_interval(secs => ?),
				    ?, ?, ?::jsonb, ?, ?, ?, ?, ?, ?, ?, ?, ?)
				on conflict (guest_id) where outcome is null do nothing""")
			.params(UUID.randomUUID(), guest, caseId, seed, times.pickAfter(), times.buildAfter(), times.endAfter(), times.tests(),
					rival.name(), json.writeValueAsString(rival.design()), rival.score(), rival.cost(), rival.botTries(), mode.name(),
					rating, arena == null ? null : arena.number(), rival.rating(), rival.savedFrom(), rival.kind().name())
			.update();
		return latestOpen(guest).orElseThrow();
	}

	/** Seconds from the start of a match, the same for both players. */
	private record Times(Integer pickAfter, int buildAfter, int endAfter, int tests) {
	}

	private Times times(Arena arena) {
		Integer pickAfter = arena == null || arena.picks() == 0 ? null : rules.readSeconds();
		int buildAfter = rules.readSeconds() + (pickAfter == null ? 0 : ranked.pickSeconds());
		return new Times(pickAfter, buildAfter, buildAfter + (arena == null ? rules.buildSeconds() : arena.buildSeconds()),
				arena == null ? rules.tests() : arena.tests());
	}

	/**
	 * One of the two in a live match.
	 *
	 * @param rating null in Casual
	 * @param arena where this player belongs, null in Casual
	 */
	record Player(UUID guest, String name, Integer rating, Arena arena) {
	}

	/**
	 * Starts a live match, or nothing if one of them is in a match already. Neither has a connection to it yet, so both have to
	 * arrive in time.
	 *
	 * @param arena where they play, null in Casual
	 * @return the match of each, in the order of the players
	 */
	Optional<List<UUID>> startLive(List<Player> players, Mode mode, String caseId, long seed, Arena arena) {
		Times times = times(arena);
		List<UUID> ids = List.of(UUID.randomUUID(), UUID.randomUUID());
		String row = """
				(?::uuid, ?::uuid, ?, ?::bigint, now() + make_interval(secs => ?::int), now() + make_interval(secs => ?), now() + make_interval(secs => ?), ?::int,
				    ?, ?, ?::int, ?::int, ?::int, ?::int, 'LIVE', ?::uuid, now())""";
		List<Object> values = new ArrayList<>();
		for (int i = 0; i < 2; i++) {
			Player me = players.get(i);
			Player other = players.get(1 - i);
			values.addAll(Arrays.asList(ids.get(i), me.guest(), caseId, seed, times.pickAfter(), times.buildAfter(), times.endAfter(), times.tests(),
					other.name(), mode.name(), me.rating(), arena == null ? null : arena.number(), me.arena() == null ? null : me.arena().number(),
					other.rating(), ids.get(1 - i)));
		}
		try {
			db.sql("""
					insert into casual_match (id, guest_id, case_id, seed, pick_at, build_at, ends_at, tests_left, opponent, mode, rating, arena,
					    home_arena, opponent_rating, kind, rival_match, gone_at)
					values\s""" + row + ", " + row).params(values).update();
			return Optional.of(ids);
		}
		catch (DuplicateKeyException inAnotherMatch) {
			return Optional.empty();
		}
	}

	/** Takes back a live match that nobody has been told about. */
	void undo(List<UUID> ids) {
		db.sql("delete from casual_match where id in (:ids) and outcome is null").param("ids", ids).update();
	}

	private static final String COLUMNS = """
			select id, guest_id, mode, kind, rival_match, case when mode = 'RANKED' then coalesce(arena, 1) end as arena,
			    case when mode = 'RANKED' then coalesce(home_arena, arena, 1) end as home_arena, case_id, seed, picks,
			    (extract(epoch from pick_at - now()) * 1000)::bigint as to_pick_ms,
			    extract(epoch from ends_at - build_at)::int as build_seconds, tests_left, opponent, opponent_design, opponent_score, opponent_cost, design,
			    score, cost, outcome, reason, rating, opponent_rating, rating_change, saved_from, (extract(epoch from build_at - now()) * 1000)::bigint as to_build_ms,
			    (extract(epoch from ends_at - now()) * 1000)::bigint as to_end_ms, (extract(epoch from now() - gone_at) * 1000)::bigint as gone_ms,
			    (extract(epoch from now() - quick_at) * 1000)::bigint as quick_ms, questions, answers, opponent_answers,
			    (extract(epoch from now() - attack_at) * 1000)::bigint as attack_ms, attacks, attacks_ready, opponent_attacks, attacked
			from casual_match\s""";

	/** Only a player's own match. {@link Referee#find} looks at the clock first. */
	Optional<Match> read(UUID guest, UUID id) {
		return db.sql(COLUMNS + "where id = ? and guest_id = ?").params(id, guest).query(Match.class).optional();
	}

	/** Both sides of a live match, or the one of any other, for nobody else to change until the transaction ends. Always in the same order. */
	List<Match> lock(UUID id) {
		String sides = "where id = ? or rival_match = ? order by id";
		db.sql("select id from casual_match " + sides + " for update").params(id, id).query(UUID.class).list();
		return db.sql(COLUMNS + sides).params(id, id).query(Match.class).list();
	}

	List<UUID> sides(UUID id) {
		return db.sql("select id from casual_match where id = ? or rival_match = ?").params(id, id).query(UUID.class).list();
	}

	/** Empty for a guest. */
	Optional<String> name(UUID guest) {
		return db.sql("select name from account where guest_id = ?").param(guest).query(String.class).optional();
	}

	/**
	 * What a live opponent is doing, as far as this player may know.
	 *
	 * @param in whether they have submitted
	 * @param testedMs since their last test, null if they had none
	 * @param goneMs since when they have no connection, null if they have one
	 * @param attacksReady whether they are done choosing their attacks
	 * @param answers to quick-fire. The player may only see those to questions that are closed
	 */
	record Seen(boolean in, Long testedMs, Long goneMs, boolean attacksReady, String answers) {
	}

	Seen seen(UUID rivalMatch) {
		return db.sql("""
				select design is not null as "in", (extract(epoch from now() - tested_at) * 1000)::bigint as tested_ms,
				    (extract(epoch from now() - gone_at) * 1000)::bigint as gone_ms, attacks_ready, answers from casual_match where id = ?""")
			.param(rivalMatch)
			.query(Seen.class)
			.single();
	}

	/** Whether a player is connected to their live match. Says nothing about one that is over. */
	void here(UUID id, boolean here) {
		db.sql("update casual_match set gone_at = case when ? then null else now() end where id = ? and kind = 'LIVE' and outcome is null")
			.params(here, id)
			.update();
	}

	/** Nobody is connected to a server that just started, and nobody is to blame for that. @return one side of each live match */
	List<UUID> allGone() {
		db.sql("""
				update casual_match set gone_at = now()
				where id in (select id from casual_match where kind = 'LIVE' and outcome is null order by id for update)""").update();
		return db.sql("select id from casual_match where kind = 'LIVE' and outcome is null and id < rival_match").query(UUID.class).list();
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
				update casual_match set tests_left = tests_left - 1, tested_at = now()
				where id = ? and outcome is null and design is null and tests_left > 0 and now() >= build_at and now() < ends_at""")
			.param(match.id())
			.update() == 1;
	}

	/** Keeps what the player submitted. False if there is something already, the match is over, or it is not the time to build. */
	boolean submit(Match match, Design design, int score, int cost, Mistake mistake) {
		return db.sql("""
				update casual_match set design = ?::jsonb, score = ?, cost = ?, bottleneck = ?, bottleneck_type = ?
				where id = ? and outcome is null and design is null and now() >= build_at and now() < ends_at""")
			.params(json.writeValueAsString(design), score, cost, mistake.bottleneck(), mistake.type(), match.id())
			.update() == 1;
	}

	/** From here on this player may see what the other one built. */
	void reveal(Match match, Match other) {
		db.sql("""
				update casual_match set opponent_design = ?::jsonb, opponent_score = ?, opponent_cost = ?, opponent_answers = ?::jsonb, opponent_attacks = ?::jsonb
				where id = ?""")
			.params(other.design(), other.score(), other.cost(), other.answers(), other.attacked() ? other.attacks() : null, match.id())
			.update();
	}

	/** @param opponentAttacks null if there is a real player to choose them */
	void startAttacks(Match match, List<Attack> opponentAttacks) {
		db.sql("update casual_match set attack_at = now(), opponent_attacks = ?::jsonb where id = ? and attack_at is null")
			.params(opponentAttacks == null ? null : json.writeValueAsString(opponentAttacks), match.id())
			.update();
	}

	/** Keeps what the player has chosen so far. False if they were done already, or it is not the time for it. */
	boolean attack(Match match, List<Attack> attacks, boolean ready, int chooseSeconds) {
		return db.sql("""
				update casual_match set attacks = ?::jsonb, attacks_ready = ?
				where id = ? and outcome is null and not attacked and not attacks_ready and now() < attack_at + make_interval(secs => ?)""")
			.params(json.writeValueAsString(attacks), ready, match.id(), chooseSeconds)
			.update() == 1;
	}

	/**
	 * Keeps the scores of the whole match, once the attacks have run.
	 *
	 * @param opponentScore null in a live match, where it comes from the other player's side
	 */
	void attacked(Match match, List<Attack> attacks, int score, Integer opponentScore) {
		db.sql("update casual_match set attacked = true, attacks = ?::jsonb, score = ?, opponent_score = coalesce(?::int, opponent_score) where id = ?")
			.params(json.writeValueAsString(attacks), score, opponentScore, match.id())
			.update();
	}

	/** Empty for null. */
	List<Attack> attacks(String saved) {
		return saved == null ? List.of() : List.of(json.readValue(saved, Attack[].class));
	}

	Design design(String saved) {
		return json.readValue(saved, Design.class);
	}

	/** @param opponentAnswers null if there is a real player to give them */
	void startQuick(Match match, List<String> questions, Map<Integer, Reply> opponentAnswers) {
		db.sql("update casual_match set quick_at = now(), questions = ?::jsonb, opponent_answers = ?::jsonb where id = ? and quick_at is null")
			.params(json.writeValueAsString(questions), opponentAnswers == null ? null : json.writeValueAsString(opponentAnswers), match.id())
			.update();
	}

	/** Keeps the first answer to a question, with the time it took. False if there is one already, or it is not open. */
	boolean answerQuick(Match match, int question, int choice, int opensAfterSeconds, int answerSeconds) {
		return db.sql("""
				update casual_match set answers = coalesce(answers, '{}') || jsonb_build_object(:question::text, jsonb_build_object('choice', :choice,
				    'ms', (extract(epoch from now() - quick_at) * 1000)::int - :opens * 1000))
				where id = :id and outcome is null and now() >= quick_at + make_interval(secs => :opens) and now() < quick_at + make_interval(secs => :opens + :lasts)
				    and not jsonb_exists(coalesce(answers, '{}'), :question::text)""")
			.param("question", question)
			.param("choice", choice)
			.param("opens", opensAfterSeconds)
			.param("lasts", answerSeconds)
			.param("id", match.id())
			.update() == 1;
	}

	/**
	 * Ends one side of a match, once. The rating changes in the same statement, and a first win earns its Supply Crate there. A
	 * win without a design of one's own, because the other one left, earns none.
	 */
	void finish(Match match, Outcome outcome, Reason reason) {
		db.sql("""
				with ended as (
				    update casual_match set outcome = ?, reason = ?, skill_change = ?, rating_change = ?, finished_at = case when ? then least(now(), ends_at) else now() end
				    where id = ? and outcome is null
				    returning id, guest_id
				)
				insert into supply_crate (guest_id, match_id) select guest_id, id from ended where ?
				on conflict (guest_id) do nothing""")
			.params(outcome.name(), reason.name(), skillChange(match, outcome), ratingChange(match, outcome), reason.isLate(), match.id(),
					outcome == Outcome.WIN && match.design() != null && !match.isChallenge())
			.update();
	}

	List<UUID> lateRanked() {
		return db.sql("select id from casual_match where mode = 'RANKED' and outcome is null and ends_at <= now()").query(UUID.class).list();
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
		int last = db.sql("select coalesce(home_arena, arena, 1) from casual_match where guest_id = ? and mode = 'RANKED' order by build_at desc limit 1")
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
		return Rating.change(match.rating(), match.opponentRating(), outcome, before, ranked.arena(match.homeArena()), ranked);
	}

	/** Never sent to the browser. */
	int skill(UUID guest) {
		return rules.startSkill()
				+ db.sql("select coalesce(sum(skill_change), 0) from casual_match where guest_id = ?").param(guest).query(Integer.class).single();
	}

	static final class Replies extends TreeMap<Integer, Reply> {
	}

	/** By question, empty for null. */
	Map<Integer, Reply> answers(String saved) {
		return saved == null ? Map.of() : json.readValue(saved, Replies.class);
	}

	List<String> questions(Match match) {
		return List.of(json.readValue(match.questions(), String[].class));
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
		return db.sql("select count(*) from casual_match where guest_id = ? and mode = 'CASUAL' and outcome = 'WIN' and kind <> 'CHALLENGE' and design is not null")
			.param(guest)
			.query(Integer.class)
			.single();
	}

	/** Which Casual win of this player's this match was, 1 for the first. */
	int casualWinNumber(Match match) {
		return db.sql("""
				select count(*) from casual_match where guest_id = ? and mode = 'CASUAL' and outcome = 'WIN' and kind <> 'CHALLENGE' and design is not null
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
				where played.id = ? and played.mode = 'CASUAL' and played.design is not null and played.outcome is not null""")
			.param(match)
			.query(Shared.class)
			.optional();
	}

	/** The match in which this player took up this challenge. */
	Optional<UUID> answer(UUID guest, UUID challenge) {
		return db.sql("select id from casual_match where guest_id = ? and kind = 'CHALLENGE' and saved_from = ? limit 1")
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
				where played.kind = 'CHALLENGE' and played.saved_from = ? and played.outcome is not null
				order by played.finished_at desc limit ?""").params(challenge, social.recentMatches()).query(Answer.class).list();
	}

	/** @param score null if nothing was submitted in time, like the opponent's */
	record Recent(UUID id, Mode mode, String opponent, Outcome outcome, Integer score, Integer opponentScore, int ratingChange) {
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

	/**
	 * What went wrong in the player's latest matches, latest first. Only where two designs were compared, so not where someone
	 * ran out of time or was gone, and not in a challenge, which counts for nothing else either.
	 */
	List<Mistake> mistakes(UUID guest) {
		return db.sql("""
				select bottleneck, bottleneck_type as type from casual_match
				where guest_id = :guest and outcome is not null and design is not null and bottleneck is not null and kind <> 'CHALLENGE' and reason in (:compared)
				order by finished_at desc, id limit :most""")
			.param("guest", guest)
			.param("compared", Arrays.stream(Reason.values()).filter(Reason::isCompared).map(Reason::name).toList())
			.param("most", social.mistakes().matches())
			.query(Mistake.class)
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
}
