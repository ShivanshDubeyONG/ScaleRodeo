package game.engine;

import java.util.List;

/** What a player built. Traffic enters through the one link whose {@code from} is {@link #USERS}. */
public record Design(List<Node> nodes, List<Link> links) {

	public static final String USERS = "users";

	public record Node(String id, String type) {
	}

	public record Link(String from, String to) {
	}
}
