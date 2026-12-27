package game.play;

import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

import game.engine.Balance;
import game.engine.Balance.Badge;
import game.play.Attempts.Best;
import game.problem.Level;

/**
 * XP, player level and badges. Always worked out from saved results, never stored, so nothing can be earned
 * twice and what was played as a guest counts from the moment of signing up.
 *
 * @param level player level, starting at 1
 * @param levelXp XP earned since that level began
 * @param cleared Solo levels with at least 1 star
 */
record Progress(int xp, int level, int levelXp, int xpPerLevel, int xpPerStar, int cleared, int levels, int stars,
		int mostStars, List<Earned> badges) {

	private static final int STARS_PER_LEVEL = 3;

	record Earned(String id, boolean earned) {
	}

	static Progress of(Balance.Progress rules, List<Level> levels, Map<String, Best> best, int casualWins) {
		Map<Integer, Integer> stars = levels.stream()
			.collect(Collectors.toMap(Level::number, level -> best.containsKey(level.id()) ? best.get(level.id()).stars() : 0));
		int all = stars.values().stream().mapToInt(Integer::intValue).sum();
		int xp = all * rules.xpPerStar();
		return new Progress(xp, 1 + xp / rules.xpPerLevel(), xp % rules.xpPerLevel(), rules.xpPerLevel(), rules.xpPerStar(),
				(int) stars.values().stream().filter(count -> count > 0).count(), levels.size(), all,
				levels.size() * STARS_PER_LEVEL,
				rules.badges().stream().map(badge -> new Earned(badge.id(), earned(badge, stars, casualWins))).toList());
	}

	private static boolean earned(Badge badge, Map<Integer, Integer> stars, int casualWins) {
		if (badge.casualWins() != null) {
			return casualWins >= badge.casualWins();
		}
		return badge.levels().isEmpty() ? stars.values().stream().anyMatch(count -> count >= badge.stars())
				: badge.levels().stream().allMatch(number -> stars.getOrDefault(number, 0) >= badge.stars());
	}
}
