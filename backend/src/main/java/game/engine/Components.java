package game.engine;

import java.util.List;

public record Components(List<String> entryPoints, List<Component> components) {

	/** Returns null for an unknown type. */
	public Component find(String type) {
		for (Component component : components) {
			if (component.type().equals(type)) {
				return component;
			}
		}
		return null;
	}
}
