package game.engine;

import java.util.List;

/** The design cannot be run at all. A design that runs and does badly is a normal result, not this. */
public class InvalidDesignException extends RuntimeException {

	/** @param code stable name for the browser and tests, such as {@code over_budget} */
	public record Issue(String code, String message) {
	}

	private final List<Issue> issues;

	public InvalidDesignException(List<Issue> issues) {
		super(issues.toString());
		this.issues = issues;
	}

	public List<Issue> issues() {
		return issues;
	}
}
