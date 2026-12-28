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
 * @param crate what a Supply Crate gives. The engine does not use it
 * @param social how much leaderboards and profiles show. The engine does not use it
 */
public record Balance(int goalPoints, int costPoints, int failurePoints, double goalFloor, List<Integer> stars,
		double busyAt, double strugglingAt, double slowestAt, double timeoutMs, double retryShare, double upShare,
		Review review, Progress progress, Casual casual, Ranked ranked, Crate crate, Social social) {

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
	 * @param tests practice tests for each match
	 * @param tieWithin points between two scores up to which the cheaper design wins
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
	 * @param lossShare how much of what a loss would cost it does cost, so active players climb
	 * @param picks components each player picks before building, 0 if the case comes with them
	 * @param bots weakest first. Each arena has its own, because more time to build means more ideas
	 */
	public record Arena(int number, int fromRating, int buildSeconds, double lossShare, int picks, List<BotLevel> bots) {

		/** The strongest bot this rating has reached. */
		public BotLevel botFor(int rating) {
			return BotLevel.reached(bots, rating);
		}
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
	public record Social(int boardRows, int recentMatches) {
	}

	/**
	 * @param from hidden skill in Casual, or rating in Ranked, from which it is this one
	 * @param patience ideas it looks at before it stops waiting for one that clearly helps
	 * @param tries ideas it looks at after that one
	 * @param comparesDelay whether it takes the faster of two designs with the same score. Without it, or null, the cheaper one
	 * @param stepByStep whether it can build up a system from parts that score nothing alone. Without it, or null, it cannot
	 */
	public record BotLevel(int from, int patience, int tries, Boolean comparesDelay, Boolean stepByStep) {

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
