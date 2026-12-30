package game.engine;

import java.util.HashMap;
import java.util.List;
import java.util.Map;

import game.engine.Problem.Kind;
import game.engine.Result.ComponentSecond;
import game.engine.Result.Overall;
import game.engine.Result.Second;
import game.engine.Station.Parcel;

/** Adds up a run and turns it into points, following section 4 of PLAN.md. */
final class Score {

	private final Problem problem;

	private final Balance balance;

	/** Answered requests by how long they took. */
	private final Map<Double, Double> answeredByDelay = new HashMap<>();

	private double good;

	private double finished;

	private double goodInFailures;

	private double finishedInFailures;

	private int secondsUp;

	private Double longestWait;

	Score(Problem problem, Balance balance) {
		this.problem = problem;
		this.balance = balance;
	}

	Second record(int second, double newRequests, double retries, List<Parcel> answered,
			List<Parcel> outdated, List<Parcel> repeated, double failed, List<ComponentSecond> components) {
		double onTime = 0;
		double onTimeWrites = 0;
		double late = 0;
		double old = 0;
		double delay = 0;
		for (Parcel parcel : answered) {
			if (parcel.delayMs() <= problem.delayLimitMs()) {
				onTime += parcel.requests();
				onTimeWrites += parcel.kind() == Kind.WRITE ? parcel.requests() : 0;
			}
			else {
				late += parcel.requests();
			}
			delay += parcel.requests() * parcel.delayMs();
			answeredByDelay.merge(parcel.delayMs(), parcel.requests(), Double::sum);
		}
		for (Parcel parcel : outdated) {
			old += parcel.requests();
			delay += parcel.requests() * parcel.delayMs();
			answeredByDelay.merge(parcel.delayMs(), parcel.requests(), Double::sum);
		}
		double twice = 0;
		for (Parcel parcel : repeated) {
			twice += parcel.requests();
			delay += parcel.requests() * parcel.delayMs();
			answeredByDelay.merge(parcel.delayMs(), parcel.requests(), Double::sum);
		}
		double answers = onTime + late + old + twice;
		double limited = 0;
		double outOfTurn = 0;
		for (ComponentSecond component : components) {
			if (component.limited() != null) {
				limited += component.limited();
			}
			if (component.line() != null) {
				outOfTurn += component.line().outOfTurn();
				longestWait = longestWait == null ? component.line().longestSeconds()
						: (Double) StrictMath.max(longestWait, component.line().longestSeconds());
			}
		}
		// Whoever is let in is answered in the same second, unless something further on is overloaded.
		double unfair = StrictMath.min(outOfTurn, onTimeWrites);
		onTime -= unfair;
		double total = answers + failed;
		boolean failure = problem.failures().stream().anyMatch(built -> Engine.active(built, second));
		if (failure) {
			goodInFailures += onTime;
			finishedInFailures += total;
		}
		else {
			good += onTime;
			finished += total;
		}
		if (total == 0 || answers / total >= balance.upShare()) {
			secondsUp++;
		}
		return new Second(second, newRequests, retries, onTime, late, old, failed, twice, unfair, limited,
				answers == 0 ? 0 : delay / answers, failure, components);
	}

	Result result(int cost, List<Second> timeline) {
		double overall = share(good + goodInFailures, finished + finishedInFailures, 0);
		double goodShare = share(good, finished, overall);
		// With no failures to survive, these points follow the overall result, so they are never free.
		double failureShare = share(goodInFailures, finishedInFailures, overall);

		double goalPoints = balance.goalPoints()
				* between0And1((goodShare - balance.goalFloor()) / (problem.target() - balance.goalFloor()));
		double costPoints = balance.costPoints() * goodShare
				* between0And1((double) (problem.budget() - cost) / (problem.budget() - problem.goodCost()));
		double failurePoints = balance.failurePoints() * failureShare;
		int total = (int) StrictMath.round(goalPoints + costPoints + failurePoints);
		int stars = (int) balance.stars().stream().filter(needed -> total >= needed).count();

		return new Result(new Result.Score(total, stars, goalPoints, costPoints, failurePoints),
				new Overall(goodShare >= problem.target(), goodShare, finishedInFailures == 0 ? null : failureShare, p99(),
						(double) secondsUp / timeline.size(), longestWait, cost),
				List.copyOf(timeline));
	}

	private Double p99() {
		double[] fastestFirst = answeredByDelay.keySet().stream().mapToDouble(delay -> delay).sorted().toArray();
		double[] amounts = new double[fastestFirst.length];
		double answered = 0;
		for (int i = 0; i < amounts.length; i++) {
			amounts[i] = answeredByDelay.get(fastestFirst[i]);
			answered += amounts[i];
		}
		double soFar = 0;
		for (int i = 0; i < amounts.length; i++) {
			soFar += amounts[i];
			if (soFar >= 0.99 * answered) {
				return fastestFirst[i];
			}
		}
		return null;
	}

	private static double share(double part, double whole, double ifEmpty) {
		return whole == 0 ? ifEmpty : part / whole;
	}

	private static double between0And1(double value) {
		return StrictMath.max(0, StrictMath.min(1, value));
	}
}
