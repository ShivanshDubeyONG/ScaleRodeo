import type { ComponentSecond, Design, Rules } from '../api.ts'
import { abilityOf, componentName, copied, holdsPeople, holdsTasks, isCache, isHelper, isPacer, lastId, limitsCallers, nodeName, roleOf, serversOf, STATES, whole } from '../names.ts'
import { Character, familyOf } from './characters.tsx'

/** What a component is and what it can take, before anything runs. */
export function PartCard({ part }: { part: Rules['offered'][number] }) {
  return (
    <li className={`part ${familyOf(part.type)}`}>
      <span className="art"><Character type={part.type} size={76} /></span>
      <div>
        <strong>{componentName(part.type)}</strong>
        <p>{roleOf(part.type)}</p>
        <b>{abilityOf(part)}, ${part.cost}</b>
      </div>
    </li>
  )
}

/** One component on the board, with what is happening to it if something is running. */
export function NodeCard({ design, rules, id, second }: { design: Design; rules: Rules; id: string; second?: ComponentSecond }) {
  const type = design.nodes.find((n) => n.id === id)!.type
  const part = rules.offered.find((c) => c.type === type)!
  const trouble = second?.state === 'STRUGGLING' || second?.state === 'DOWN'
  return (
    <section className="card node-card wide-only">
      <div className="node-top">
        <span className={`art ${trouble ? 'hot' : familyOf(type)}`}><Character type={type} state={second?.state} size={84} /></span>
        <div>
          <h2>{nodeName(design, id)}</h2>
          {second ? <strong className={trouble ? 'bad' : ''}>{STATES[second.state]}</strong> : <p>{roleOf(type)}</p>}
        </div>
      </div>
      <dl>
        {second && !isHelper(type) && <Row name="Receiving" value={`${whole(second.received)}/s`} bad={second.received > second.capacity} />}
        {holdsPeople(type) ? <Row name="Lets in" value={`${whole(second?.line?.letIn ?? part.admits)}/s`} />
          : holdsTasks(type) ? <Row name="Room for" value={`${whole(part.holds)} tasks`} />
          : limitsCallers(type) ? <Row name="Each caller may send" value={`${whole(part.admits)}/s`} />
          : isHelper(type) || isPacer(type) ? <Row name="Does" value={abilityOf(part)} />
          : <Row name="Can handle" value={`${whole(second?.capacity ?? part.capacity)}/s`} />}
        {second?.size != null && <Row name="Counts for" value={serversOf(second.size)} />}
        {isCache(type) && <Row name="Room for" value={`${whole(part.holds)} items`} />}
        {answers(second) && <Row name="Delay" value={`${whole(second!.delayMs)} ms`} />}
        {second && second.waiting >= 1 && <Row name="Waiting" value={whole(second.waiting)} />}
        {second?.line && second.line.longestSeconds >= 1 && <Row name="Longest wait" value={`${second.line.longestSeconds} s`} />}
        {second?.line && second.line.outOfTurn >= 1 && <Row name="Out of turn" value={`${whole(second.line.outOfTurn)}/s`} bad />}
        {second?.limited != null && <Row name="Turned away" value={`${whole(second.limited)}/s`} />}
        {second?.behindSeconds != null && second.behindSeconds >= 0.1 && <Row name="Behind" value={`${second.behindSeconds.toFixed(1)} s`} />}
        {second?.apart != null && <Row name="Writes it never saw" value={whole(second.apart)} bad />}
        {second?.shard && <Row name="Shard" value={`${second.shard.number} of ${second.shard.of}`} />}
        {second?.shard && rules.move && <Row name="Records copied" value={copied(second.shard)} bad={second.shard.inUse && second.shard.copied < 1} />}
        {second?.shard && rules.busiest && <Row name="For the busiest one" value={`${whole(second.shard.busiest)}/s`} />}
        {second?.ids && <Row name="Last number" value={lastId(second.ids)} />}
        {second?.ids && second.ids.taken >= 1 && <Row name="Number already taken" value={`${whole(second.ids.taken)}/s`} bad />}
        {rules.busiest?.leavesEvery && second?.hitShare != null && <Row name="Had the answer" value={`${Math.round(second.hitShare * 100)}%`} />}
        {second && second.errors >= 1 && <Row name={second.line ? 'Lost' : 'Failed'} value={`${whole(second.errors)}/s`} bad />}
        <Row name="Cost" value={`$${part.cost}`} />
      </dl>
    </section>
  )
}

/** Whether its own delay says something. In a line with a limit, how long people wait does. */
export const answers = (second?: ComponentSecond) => !!second && !second.line && second.received > 0 && second.state !== 'DOWN'

export function Row({ name, value, note, bad = false }: { name: string; value: string; note?: string; bad?: boolean }) {
  return (
    <div>
      <dt>{name}{note && <small> {note}</small>}</dt>
      <dd className={bad ? 'bad' : ''}>{value}</dd>
    </div>
  )
}
