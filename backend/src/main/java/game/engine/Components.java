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

	Role role(Design design, String nodeId) {
		return design.nodes().stream().filter(node -> node.id().equals(nodeId)).findFirst()
			.map(node -> find(node.type()).role())
			.orElseThrow();
	}
}
