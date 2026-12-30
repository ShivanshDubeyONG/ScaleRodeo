package game.play;

import java.util.List;
import java.util.Optional;
import java.util.UUID;
import java.util.function.Predicate;

import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionTemplate;

import game.engine.Attacks;
import game.engine.Attacks.Attack;
import game.engine.Balance;
import game.engine.Balance.Quick;
import game.engine.Balance.QuickLevel;
import game.engine.Design;
import game.engine.Engine;
import game.engine.Problem;
import game.play.Matches.Kind;
import game.play.Matches.Match;
import game.play.Matches.Open;
import game.play.Verdict.Outcome;
import game.play.Verdict.Reason;
import game.problem.Cases;
import game.problem.Level;
import game.problem.Mode;

/**
 * Moves matches on. Whatever is due by PostgreSQL's clock happens here and nowhere else, for every kind of opponent. The rows
 * of a match are locked meanwhile, both of them if it is live. So two players, two tabs or a request and a deadline at the
 * same moment come one after the other, and a match ends once.
 */
@Component
class Referee {

	private final Matches matches;

	private final Balance balance;

	private final QuickFire quickFire;

	private final Attacks attacks;

	private final Cases cases;

	private final Engine engine;

	private final TransactionTemplate together;

	Referee(Matches matches, Balance balance, QuickFire quickFire, Attacks attacks, Cases cases, Engine engine, TransactionTemplate together) {
		this.matches = matches;
		this.balance = balance;
		this.quickFire = quickFire;
		this.attacks = attacks;
		this.cases = cases;
		this.engine = engine;
		this.together = together;
	}

	/** The match this player is in, if any. There is one at a time over both modes, because the clock runs on. */
	Optional<Open> open(UUID guest) {
		matches.latestOpen(guest).ifPresent(open -> settle(open.match()));
		return matches.latestOpen(guest);
	}

	/** Only a player's own match, so an id from somewhere else finds nothing. */
	Optional<Match> find(UUID guest, UUID id) {
		if (matches.read(guest, id).filter(match -> !match.isOver()).isPresent()) {
			settle(id);
		}
		return matches.read(guest, id);
	}

	/** Ends Ranked matches whose player did not come back. Or whoever is losing could keep a place on a leaderboard that way. */
	void settleLateRanked() {
		matches.lateRanked().forEach(this::settle);
	}

	/** Does what is due in this match. @return milliseconds until something may be due again, or null if it is over */
	Long settle(UUID id) {
		return together.execute(transaction -> {
			List<Match> sides = matches.lock(id);
			while (!sides.isEmpty() && !sides.getFirst().isOver() && moveOn(sides)) {
				sides = matches.lock(id);
			}
			return sides.isEmpty() || sides.getFirst().isOver() ? null : (Long) Math.max(0, untilNext(sides));
		});
	}

	/** Takes the design a player hands in, which is final. False if this is not the time for it, or there is one already. */
	boolean submit(Match match, Design design, int score, int cost, Mistake mistake) {
		boolean taken = Boolean.TRUE.equals(together.execute(transaction -> {
			matches.lock(match.id());
			return matches.submit(match, design, score, cost, mistake);
		}));
		settle(match.id());
		return taken;
	}

	/** Keeps what the player has chosen to do to the other design. False if this is not the time for it, or it was final already. */
	boolean attack(Match match, List<Attack> chosen, boolean ready) {
		boolean taken = Boolean.TRUE.equals(together.execute(transaction -> {
			matches.lock(match.id());
			return matches.attack(match, chosen, ready, balance.attacks().chooseSeconds());
		}));
		settle(match.id());
		return taken;
	}

	/** One step, if one is due. */
	private boolean moveOn(List<Match> sides) {
		Match one = sides.getFirst();
		long phaseLeft = untilPhaseEnds(one);
		long firstGone = sides.stream().mapToLong(this::untilLost).min().orElseThrow();
		if (one.isAttacking() && sides.stream().allMatch(Match::attacksReady)) {
			runAttacks(sides);
			return true;
		}
		if (!one.isAttacking() && !one.isQuick() && sides.stream().allMatch(side -> side.design() != null)) {
			if (count(one) > 0) {
				startAttacks(sides);
			}
			else {
				compare(sides);
			}
			return true;
		}
		if (firstGone <= 0 && firstGone <= phaseLeft) {
			lose(sides, side -> untilLost(side) == firstGone, Reason.LEFT, Reason.THEY_LEFT, Reason.BOTH_LEFT);
			return true;
		}
		if (phaseLeft <= 0 && one.isAttacking()) {
			runAttacks(sides);
			return true;
		}
		if (phaseLeft <= 0 && one.isQuick()) {
			decideQuick(sides);
			return true;
		}
		if (phaseLeft <= 0) {
			lose(sides, side -> side.design() == null, Reason.TIME, Reason.THEIR_TIME, Reason.BOTH_TIME);
			return true;
		}
		return false;
	}

	/** Nothing can change any more, so both may see what the other one submitted, if anything. Each side gets a copy. */
	private void reveal(List<Match> sides) {
		sides.stream().filter(Match::isLive).forEach(side -> matches.reveal(side, other(sides, side)));
	}

	/** Ends a match that is lost without a comparison, possibly for both. */
	private void lose(List<Match> sides, Predicate<Match> isLost, Reason mine, Reason theirs, Reason both) {
		reveal(sides);
		boolean all = sides.size() == 2 && sides.stream().allMatch(isLost);
		for (Match side : sides) {
			boolean lost = isLost.test(side);
			matches.finish(side, lost ? Outcome.LOSS : Outcome.WIN, all ? both : lost ? mine : theirs);
		}
	}

	/** How many attacks each player has in this match. */
	int count(Match match) {
		return match.arena() == null ? 0 : balance.ranked().arena(match.arena()).attacks();
	}

	/** Both designs are in, so both players see them. A bot also chooses for a saved design, whose player is not there. */
	private void startAttacks(List<Match> sides) {
		reveal(sides);
		for (Match side : sides) {
			matches.startAttacks(side, side.isLive() ? null : attacks.bot(matches.design(side.design()), level(side).known(), count(side), side.seed(),
					balance.attacks().botFor(side.opponentRating()).looksAt()));
		}
	}

	/** What a player did not choose in time is drawn. Then the attacks run, and both scores are for the whole match. */
	private void runAttacks(List<Match> sides) {
		for (Match side : sides) {
			Match other = side.isLive() ? other(sides, side) : null;
			List<Attack> mine = chosen(side, side.opponentDesign());
			List<Attack> theirs = other == null ? matches.attacks(side.opponentAttacks()) : chosen(other, side.design());
			matches.attacked(side, mine, total(side, side.design(), theirs), other == null ? (Integer) total(side, side.opponentDesign(), mine) : null);
		}
		compare(matches.lock(sides.getFirst().id()));
	}

	private List<Attack> chosen(Match by, String target) {
		return attacks.complete(matches.attacks(by.attacks()), matches.design(target), count(by), by.seed());
	}

	private int total(Match match, String saved, List<Attack> against) {
		Design design = matches.design(saved);
		Problem complete = level(match).complete();
		return attacks.total(engine.run(design, complete, match.seed()), attacks.run(design, complete, match.seed(), against));
	}

	private Level level(Match match) {
		return cases.find(match.mode(), match.caseId()).orElseThrow();
	}

	/** The higher score wins. If they are close, a live player or a bot goes on to quick-fire. A saved design cannot, so there the cheaper one wins. */
	private void compare(List<Match> sides) {
		reveal(sides);
		sides = matches.lock(sides.getFirst().id());
		Match one = sides.getFirst();
		boolean close = Math.abs(one.score() - one.opponentScore()) <= balance.casual().tieWithin();
		if (close && (one.isLive() || one.kind() == Kind.BOT)) {
			List<String> questions = quickFire.draw(one.seed());
			sides.forEach(side -> matches.startQuick(side, questions, side.isLive() ? null : quickFire.bot(questions, side.seed(), quickLevel(side))));
			return;
		}
		for (Match side : sides) {
			Verdict verdict = Verdict.of(side.score(), side.cost(), side.opponentScore(), side.opponentCost(), balance.casual().tieWithin());
			matches.finish(side, verdict.outcome(), verdict.reason());
		}
	}

	private QuickLevel quickLevel(Match match) {
		Balance.Quick rules = balance.quick();
		return match.mode() == Mode.RANKED ? Quick.at(rules.ranked(), match.opponentRating()) : Quick.at(rules.casual(), matches.skill(match.guestId()));
	}

	private void decideQuick(List<Match> sides) {
		reveal(sides);
		for (Match side : matches.lock(sides.getFirst().id())) {
			int lead = quickFire.lead(matches.questions(side), side.seed(), matches.answers(side.answers()), matches.answers(side.opponentAnswers()));
			matches.finish(side, lead > 0 ? Outcome.WIN : lead < 0 ? Outcome.LOSS : Outcome.DRAW, lead == 0 ? Reason.QUICK_EVEN : Reason.QUICK);
		}
	}

	private static Match other(List<Match> sides, Match side) {
		return sides.stream().filter(each -> each != side).findFirst().orElseThrow();
	}

	private long untilNext(List<Match> sides) {
		Match one = sides.getFirst();
		long step = one.isQuick() ? quickFire.step(one.quickMs()).msLeft() : untilPhaseEnds(one); // every step of quick-fire shows something new
		return Math.min(step, sides.stream().mapToLong(this::untilLost).min().orElseThrow());
	}

	private long untilPhaseEnds(Match match) {
		return match.isQuick() ? quickFire.totalMs() - match.quickMs()
				: match.isAttacking() ? balance.attacks().chooseSeconds() * 1000L - match.attackMs() : match.toEndMs();
	}

	/** How much longer a player may stay away. Only counts in a live match, because only there someone is waiting. */
	private long untilLost(Match side) {
		return !side.isLive() || side.goneMs() == null ? Long.MAX_VALUE : balance.live().graceSeconds() * 1000L - side.goneMs();
	}
}
