package game.problem;

import java.io.IOException;
import java.util.List;
import java.util.Optional;

import org.springframework.stereotype.Component;

import game.engine.Components;
import tools.jackson.databind.json.JsonMapper;

/** The problems for matches. Kept apart from the Solo levels, because players would know the answers to those. */
@Component
public class Cases {

	private final List<Level> cases;

	public Cases(JsonMapper json, Components components) throws IOException {
		cases = Levels.load("casual", json, components);
	}

	public List<Level> all() {
		return cases;
	}

	public Optional<Level> find(String id) {
		return cases.stream().filter(each -> each.id().equals(id)).findFirst();
	}
}
