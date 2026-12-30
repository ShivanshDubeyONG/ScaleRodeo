package game.engine;

import java.util.List;

import game.engine.Result.State;

/**
 * balance.json.
 *
 * @param goalFloor share of good requests that earns 0 goal points
 * @param stars scores needed for 1, 2 and 3 stars
 * @param busyAt load at which a component is busy
 * @param strugglingAt load at which a component is struggling
 * @param slowestAt load at which delay stops climbing, and only waiting adds to it
 * @param timeoutMs how long a request waits in line before it fails
 * @param retryShare share of failed requests that come back in the next second
 * @param upShare share of requests that must be answered for a second to count as up
 * @param review limits for match review
 * @param progress what Solo stars are worth. The engine does not use it
 * @param casual rules of a Casual match. The engine does not use them
 * @param ranked what is different in a Ranked match. The engine does not use it
 * @param live how two real players find each other and stay in touch. The engine does not use it
 * @param quick the quick-fire round after a close match. The engine does not use it
 * @param attacks the attack phase, from the first arena that has one
 * @param breaker how a circuit breaker reacts
 * @param scaling when an autoscaler adds and removes servers
 * @param shedding how load shedding finds out how much it can let through
 * @param failover what happens to a database that part of the servers cannot reach
 * @param crate what a Supply Crate gives. The engine does not use it
 * @param social how much leaderboards and profiles show. The engine does not use it
 */
public record Balance(int goalPoints, int costPoints, int failurePoints, double goalFloor, List<Integer> stars,
		double busyAt, double strugglingAt, double slowestAt, double timeoutMs, double retryShare, double upShare,
		Review review, Progress progress, Casual casual, Ranked ranked, Live live, Quick quick, Attacks attacks, Breaker breaker, Scaling scaling, Shedding shedding, Failover failover, Crate crate, Social social) {

	/**
	 * @param bigChange score change that makes a component great or a blunder, instead of good or a mistake
	 * @param steps most changes tried one after another to find a stronger design
	 * @param heldUpBelow share of its normal capacity below which a server is waiting for something
	 * @param slowAnswerMs delay from which something else is slow enough to hold a server up
	 */
	public record Review(int bigChange, int steps, double heldUpBelow, double slowAnswerMs) {
	}

	/**
	 * @param xpPerStar XP for each star of a level's best result
	 * @param xpPerLevel XP between two player levels
	 */
	public record Progress(int xpPerStar, int xpPerLevel, List<Badge> badges) {
	}

	/**
	 * @param stars stars needed
	 * @param levels numbers of the Solo levels that all need them. Empty means any one level will do
	 * @param casualWins Casual matches to win instead. Null for a badge from Solo
	 */
	public record Badge(String id, int stars, List<Integer> levels, Integer casualWins) {
	}

	/**
	 * @param tests practice tests for each match. In Ranked the arena says how many
	 * @param tieWithin points between two scores up to which quick-fire decides, or against a saved design the lower cost
	 * @param startSkill hidden skill of a new player, between 0 and {@code mostSkill}
	 * @param skillStep how much a win adds and a loss takes away
	 * @param worthwhile points a bot has to gain in practice before an idea counts as clearly helping
	 * @param bots weakest first
	 * @param doneFrom earliest share of the building time after which a bot says it is done
	 * @param doneTo latest share
	 * @param testingSeconds how long a bot says it is testing, each time
	 */
	public record Casual(int readSeconds, int buildSeconds, int tests, int tieWithin, int startSkill, int mostSkill,
			int skillStep, int worthwhile, List<BotLevel> bots, double doneFrom, double doneTo, int testingSeconds, List<String> names) {

		/** The strongest bot this skill has reached. */
		public BotLevel botFor(int skill) {
			return BotLevel.reached(bots, skill);
		}
	}

	/**
	 * @param afterLevel number of the Solo level that opens Ranked with its first star
	 * @param most what a win against someone far stronger adds to the rating
	 * @param fastMost the same in the first {@code fastMatches} matches, so a rating finds its place sooner
	 * @param savedWithin furthest a saved opponent's rating may be from the player's
	 * @param botWithin furthest a bot's rating may be from the player's
	 * @param dropBelow how far below its line a rating has to fall before the player leaves an arena
	 * @param pickSeconds how long players have to pick components, in arenas where they do
	 * @param free components that everyone has without picking them
	 * @param arenas lowest first, numbered from 1
	 */
	public record Ranked(int afterLevel, int startRating, int most, int fastMost, int fastMatches, int savedWithin, int botWithin,
			int dropBelow, int pickSeconds, List<String> free, List<Arena> arenas) {

		public Arena arena(int number) {
			return arenas.get(number - 1);
		}

		/** Where a player from this arena belongs with this rating. Up on the line of the next one, down only well below its own. */
		public Arena arenaAt(int number, int rating) {
			Arena arena = arena(number);
			while (number < arenas.size() && rating >= arena(number + 1).fromRating()) {
				arena = arena(++number);
			}
			while (number > 1 && rating <= leaveAt(arena)) {
				arena = arena(--number);
			}
			return arena;
		}

		/** The rating at which a player drops out of this arena. */
		public int leaveAt(Arena arena) {
			return arena.fromRating() - dropBelow;
		}
	}

	/**
	 * @param tests practice tests for each match
	 * @param lossShare how much of what a loss would cost it does cost, so active players climb
	 * @param picks components each player picks before building, 0 if the case comes with them
	 * @param attacks how many each player chooses for the other's design, 0 for no attack phase
	 * @param bots weakest first. Each arena has its own, because more time to build means more ideas
	 */
	public record Arena(int number, int fromRating, int buildSeconds, int tests, double lossShare, int picks, int attacks, List<BotLevel> bots) {

		/** The strongest bot this rating has reached. */
		public BotLevel botFor(int rating) {
			return BotLevel.reached(bots, rating);
		}
	}

	/**
	 * @param searchSeconds how long a player waits for a live opponent before a saved design or a bot takes that place
	 * @param ratingWithin furthest the ratings of two live opponents may be apart
	 * @param skillWithin the same for hidden skill, in Casual
	 * @param savedSkillWithin furthest the hidden skill behind a saved Casual design may be from the player's
	 * @param graceSeconds how long a player may be gone from a live match before it is lost
	 * @param askSeconds how often a connection is asked whether it is still there
	 * @param silentSeconds how long it may stay silent before it counts as gone
	 */
	public record Live(int searchSeconds, int ratingWithin, int skillWithin, int savedSkillWithin, int graceSeconds, int askSeconds, int silentSeconds) {
	}

	/**
	 * @param questions in each round
	 * @param introSeconds before the first one
	 * @param answerSeconds how long each one takes answers
	 * @param showSeconds how long its answer is shown after that
	 * @param casual bots by the player's hidden skill, weakest first
	 * @param ranked bots by their rating, weakest first
	 */
	public record Quick(int questions, int introSeconds, int answerSeconds, int showSeconds, List<QuickLevel> casual, List<QuickLevel> ranked) {

		/** The strongest one that this skill or rating has reached. */
		public static QuickLevel at(List<QuickLevel> levels, int strength) {
			return levels.stream().filter(level -> level.from() <= strength).reduce((weaker, stronger) -> stronger).orElseThrow();
		}
	}

	/**
	 * The attacks run in a test of their own, one after the other, without the failures that are built into the case.
	 *
	 * @param chooseSeconds for choosing them
	 * @param points how many of the 100 points surviving them is worth
	 * @param from when each one begins, as a share of the test
	 * @param lastsSeconds how long each one lasts
	 * @param spikeTimes how much a traffic spike multiplies the traffic
	 * @param hotKeyShare reads for one record that a hot key adds, as a share of the others
	 * @param slowBy how much slower a slow database gets
	 * @param bots by rating, weakest first
	 */
	public record Attacks(int chooseSeconds, int points, List<Double> from, int lastsSeconds, double spikeTimes, double hotKeyShare, double slowBy,
			List<AttackLevel> bots) {

		public AttackLevel botFor(int rating) {
			return bots.stream().filter(level -> level.from() <= rating).reduce((weaker, stronger) -> stronger).orElseThrow();
		}
	}

	/** @param looksAt how many of the possible attacks a bot thinks through before it takes the worst ones */
	public record AttackLevel(int from, int looksAt) {
	}

	/**
	 * @param opensBelow share of good answers from what is behind it under which it opens
	 * @param tries share of requests it lets through while it is open, to see how things are
	 * @param grows how much more it lets through after every good second, until it is closed
	 */
	public record Breaker(double opensBelow, double tries, double grows) {
	}

	/**
	 * @param aims how busy it wants the servers to be
	 * @param growsAt how busy they have to be before it adds some
	 * @param shrinksAt how quiet they have to be before it takes some away
	 * @param shrinksTo what is left of them after each second of that, as a share
	 * @param mostAtOnce how many times as many it orders at once, at most
	 */
	public record Scaling(double aims, double growsAt, double shrinksAt, double shrinksTo, double mostAtOnce) {
	}

	/**
	 * @param aims how busy it lets the busiest component behind it get
	 * @param grows how much more it lets through than the second before, at most, so it does not swing back and forth
	 */
	public record Shedding(double aims, double grows) {
	}

	/**
	 * @param reaches share of requests that still reach a database that is cut off
	 * @param recentSeconds reads mostly ask for what was written in the last seconds, this many
	 * @param repairPerSecond writes a second that can be sorted out, after two databases took different ones
	 */
	public record Failover(double reaches, int recentSeconds, double repairPerSecond) {
	}

	/**
	 * How well a bot does in quick-fire.
	 *
	 * @param from the skill or rating it starts at
	 * @param right how often it knows the answer
	 * @param fastestMs it never answers faster than this
	 * @param slowestMs nor slower
	 */
	public record QuickLevel(int from, double right, int fastestMs, int slowestMs) {
	}

	/**
	 * @param gives the variant it unlocks
	 * @param insteadOf the component a player picks it in place of
	 */
	public record Crate(String gives, String insteadOf) {
	}

	/**
	 * @param boardRows most players on a leaderboard, besides whoever is looking
	 * @param recentMatches latest matches in a profile, and latest answers to a challenge
	 */
	public record Social(int boardRows, int recentMatches, Mistakes mistakes) {
	}

	/**
	 * When a player gets to see what keeps going wrong.
	 *
	 * @param matches latest matches it looks at
	 * @param fewest matches it needs to say anything
	 * @param repeats matches the same thing has to show up in
	 */
	public record Mistakes(int matches, int fewest, int repeats) {
	}

	/**
	 * @param from hidden skill in Casual, or rating in Ranked, from which it is this one
	 * @param patience ideas it looks at before it stops waiting for one that clearly helps
	 * @param tries ideas it looks at after that one
	 * @param comparesDelay whether it takes the faster of two designs with the same score. Without it, or null, the cheaper one
	 * @param stepByStep whether it can build up a system from parts that score nothing alone. Without it, or null, it cannot
	 * @param atOnce most changes in one idea, null for the usual two. Big systems need more parts before anything works
	 * @param plans systems it thinks of before it picks components. It builds on the best. Null for one, only used to pick
	 */
	public record BotLevel(int from, int patience, int tries, Boolean comparesDelay, Boolean stepByStep, Integer atOnce, Integer plans) {

		public BotLevel(int from, int patience, int tries, Boolean comparesDelay, Boolean stepByStep) {
			this(from, patience, tries, comparesDelay, stepByStep, null, null);
		}

		private static BotLevel reached(List<BotLevel> bots, int strength) {
			return bots.stream().filter(bot -> strength >= bot.from()).reduce((weaker, stronger) -> stronger).orElseThrow();
		}

		/** The most ideas it can look at. */
		public int most() {
			return patience + tries;
		}
	}

	State state(double load) {
		return load >= strugglingAt ? State.STRUGGLING : load >= busyAt ? State.BUSY : State.IDLE;
	}
}
