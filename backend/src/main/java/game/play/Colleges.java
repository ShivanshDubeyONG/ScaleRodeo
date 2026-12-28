package game.play;

import java.util.List;

/**
 * The colleges a player can choose from. A new one is a new line in colleges.json.
 *
 * @param source where the list is from
 */
public record Colleges(String source, List<College> all) {

	/** @param id kept with the account, so it never changes */
	public record College(String id, String name) {
	}

	/** Null for null, and for one that is no longer on the list. */
	String nameOf(String id) {
		return all.stream().filter(college -> college.id().equals(id)).map(College::name).findFirst().orElse(null);
	}
}
