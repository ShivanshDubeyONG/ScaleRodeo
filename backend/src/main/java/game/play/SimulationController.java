package game.play;

import java.util.List;
import java.util.Map;

import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import game.engine.Component;
import game.engine.Components;
import game.engine.Design;
import game.engine.Engine;
import game.engine.InvalidDesignException;
import game.engine.InvalidDesignException.Issue;
import game.engine.Problem.Kind;
import game.engine.Problem.Popular;
import game.engine.Result;
import game.play.LevelController.TestResult;
import game.problem.Sandbox;
import game.problem.Sandbox.Amount;
import game.problem.Sandbox.Event;

/** Simulation mode, for players with an account. Nothing here is saved, so it can never touch Solo progress. */
@RestController
@RequestMapping("/api/simulate")
class SimulationController {

	record SandboxView(int seconds, Map<Kind, Amount> traffic, Map<Kind, Popular> popular, double queriesPerRead,
			double queriesPerWrite, double distanceMs, int maxWaitSeconds, int fairWithinSeconds, double delayLimitMs, double target, List<Component> offered, Map<String, Integer> limits,
			List<String> entryPoints, double spikeTimes, double slowBy, int lastsSeconds) {
	}

	/**
	 * @param traffic requests per second of each kind
	 * @param events everything the player did during the replay, in any order
	 */
	record Simulation(Design design, Map<Kind, Double> traffic, List<Event> events) {
	}

	private final Sandbox sandbox;

	private final Components components;

	private final Engine engine;

	SimulationController(Sandbox sandbox, Components components, Engine engine) {
		this.sandbox = sandbox;
		this.components = components;
		this.engine = engine;
	}

	@GetMapping
	SandboxView show() {
		Guests.mustBeSignedIn();
		return new SandboxView(sandbox.seconds(), sandbox.traffic(), sandbox.popular(), sandbox.queriesPerRead(),
				sandbox.queriesPerWrite(), sandbox.distanceMs(), sandbox.maxWaitSeconds(), sandbox.fairWithinSeconds(), sandbox.delayLimitMs(), sandbox.target(),
				sandbox.offered().stream().map(components::find).toList(), sandbox.limits(), components.entryPoints(),
				sandbox.spikeTimes(), sandbox.slowBy(), sandbox.lastsSeconds());
	}

	@PostMapping
	TestResult run(@RequestBody Simulation wanted) {
		Guests.mustBeSignedIn();
		List<Issue> issues = sandbox.check(wanted.design(), wanted.traffic(), wanted.events(), components);
		if (!issues.isEmpty()) {
			throw new InvalidDesignException(issues);
		}
		Result result = engine.run(wanted.design(), sandbox.problem(wanted.design(), wanted.traffic(), wanted.events()),
				sandbox.seed());
		return new TestResult(result.overall(), result.timeline());
	}
}
