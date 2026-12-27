package game.problem;

import java.io.IOException;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import org.springframework.stereotype.Component;

import game.engine.Components;
import tools.jackson.databind.json.JsonMapper;

/** The problems for matches. Kept apart from the Solo levels, because players would know the answers to those. */
@Component
public class Cases {

	private final Map<Mode, List<Level>> cases;

	public Cases(JsonMapper json, Components components) throws IOException {
		cases = Map.of(Mode.CASUAL, Levels.load("casual", json, components), Mode.RANKED, Levels.load("ranked", json, components));
	}

	public List<Level> of(Mode mode) {
		return cases.get(mode);
	}

	public Optional<Level> find(Mode mode, String id) {
		return of(mode).stream().filter(each -> each.id().equals(id)).findFirst();
	}
}
