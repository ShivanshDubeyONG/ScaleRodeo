package game.engine;

import java.util.ArrayList;
import java.util.List;

/** Work or people waiting for their turn, in groups that arrived in the same second. The oldest group comes first. */
final class WaitingLine {

	record Group(int since, double amount) {
	}

	private List<Group> groups = new ArrayList<>();

	void join(int second, double amount) {
		if (amount > 0) {
			groups.add(new Group(second, amount));
		}
	}

	/**
	 * Takes some out.
	 *
	 * @param inOrder oldest first. Otherwise everyone who waits has the same chance, however long they have been there
	 */
	List<Group> take(double wanted, boolean inOrder) {
		double total = total();
		if (wanted >= total) {
			List<Group> all = groups;
			groups = new ArrayList<>();
			return all;
		}
		List<Group> taken = new ArrayList<>();
		List<Group> left = new ArrayList<>();
		double open = wanted;
		for (Group group : groups) {
			double part = inOrder ? StrictMath.min(group.amount(), open) : group.amount() * wanted / total;
			open -= part;
			if (part > 0) {
				taken.add(new Group(group.since(), part));
			}
			if (group.amount() > part) {
				left.add(new Group(group.since(), group.amount() - part));
			}
		}
		groups = left;
		return taken;
	}

	/** Everyone who arrived in this second or before leaves. */
	double leave(int second) {
		double gone = 0;
		List<Group> left = new ArrayList<>();
		for (Group group : groups) {
			if (group.since() <= second) {
				gone += group.amount();
			}
			else {
				left.add(group);
			}
		}
		groups = left;
		return gone;
	}

	double total() {
		double total = 0;
		for (Group group : groups) {
			total += group.amount();
		}
		return total;
	}

	/** When the oldest group arrived, or {@code otherwise} if nobody waits. */
	int oldest(int otherwise) {
		return groups.isEmpty() ? otherwise : groups.getFirst().since();
	}
}
