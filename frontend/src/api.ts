export interface Design {
  nodes: { id: string; type: string }[]
  links: { from: string; to: string }[]
}

export type State = 'IDLE' | 'BUSY' | 'STRUGGLING' | 'DOWN'

export interface ComponentSecond {
  id: string
  type: string
  received: number
  capacity: number
  load: number
  delayMs: number
  errors: number
  waiting: number
  /** Share of what a cache or CDN was asked for that it had. */
  hitShare: number | null
  /** How far a replica is behind its database. */
  behindSeconds: number | null
  /** What a rate limiter turned away on purpose. */
  limited: number | null
  /** What happened in a line with a time limit. */
  line: { letIn: number; outOfTurn: number; gaveUp: number; longestSeconds: number } | null
  /** Which records a database behind sharding has. */
  shard: Shard | null
  /** What it has numbered, in a level where every record needs its own number. */
  ids: Ids | null
  /** How many servers this one counts for, where something adds and removes them. */
  size: number | null
  /** Writes that it does not have, because another database took them while they could not reach each other. */
  apart: number | null
  state: State
}

export interface Ids {
  /** The number an ID generator puts in front, null for a database that counts for itself. */
  generator: number | null
  last: number
  /** Writes refused this second, because another database had handed out the same number. */
  taken: number
}

export interface Shard {
  number: number
  of: number
  /** Queries this second for what everyone wants. */
  busiest: number
  /** Share of its records it has. */
  copied: number
  /** Whether requests are sent to it yet. */
  inUse: boolean
}

export interface Second {
  second: number
  newRequests: number
  retries: number
  good: number
  late: number
  /** Answered with old data, or by a database that does not have the record. */
  old: number
  failed: number
  /** Writes that were done a second time. */
  twice: number
  /** Answered in time, but let in out of turn. */
  unfair: number
  /** Turned away on purpose. Not part of the score. */
  limited: number
  delayMs: number
  failure: boolean
  components: ComponentSecond[]
}

export interface Overall {
  goalMet: boolean
  goodShare: number
  failureGoodShare: number | null
  p99DelayMs: number | null
  uptime: number
  longestWaitSeconds: number | null
  cost: number
}

export interface LevelSummary {
  id: string
  number: number
  chapter: number
  /** Whether this player has to sign in first. */
  locked: boolean
  title: string
  bestScore: number | null
  bestStars: number
}

export interface Part {
  type: string
  cost: number
  capacity: number
  delayMs: number
  /** Items or tasks it has room for. */
  holds: number
  /** What it lets through each second: from each caller for a rate limiter, from everyone for a checkout queue. */
  admits: number
  /** How long it takes to notice that something is down, or to start. */
  healthCheckSeconds: number
  /** What only a few types have. */
  special: { scaling: { most: number } | null; retryAfter: number[] | null; spread: boolean | null } | null
  connectsTo: string[]
}

/** What the board, the replay and the results need to know, in Solo and in Simulation. */
export interface Rules {
  seconds: number
  queriesPerRead: number
  queriesPerWrite: number
  /** Extra delay for files that do not come from a CDN. */
  distanceMs: number
  /** How long a task or a person may wait in line, 0 for no limit. */
  maxWaitSeconds: number
  /** Orders let in further ahead of someone still waiting count as out of turn, 0 if nobody counts. */
  fairWithinSeconds: number
  /** One thing that many reads ask for, if the level is about that. */
  busiest?: { share: number; leavesEvery: number | null } | null
  /** Records that change databases during the test. */
  move?: { from: string[]; records: number; copyPerSecond: number; earlyAt: number } | null
  /** Whether every write makes a record that needs its own number. */
  uniqueIds?: boolean
  delayLimitMs: number
  target: number
  /** Missing where money is no object. */
  budget?: number
  offered: Part[]
  /** Most of a component type this level allows, for types it limits. */
  limits: Record<string, number>
  /** Component types that Users may connect to. */
  entryPoints: string[]
}

export interface Level extends Omit<LevelSummary, 'chapter' | 'locked'>, Rules {
  story: string
  goal: string
  flows: { kind: string; perSecond: number; from: number; to: number }[]
  budget: number
  goodCost: number
  startingDesign: Design
}

export type Kind = 'READ' | 'WRITE' | 'STATIC' | 'TASK'

/** Requests per second of each kind. */
export type Traffic = Record<Kind, number>

export interface Sandbox extends Rules {
  traffic: Record<Kind, { start: number; most: number }>
  popular: Partial<Record<Kind, { share: number; items: number }>>
  spikeTimes: number
  slowBy: number
  /** How long a spike or a slow database lasts. */
  lastsSeconds: number
}

/** Something the player did during a replay. The second counts from 0. */
export interface GameEvent {
  action: 'KILL' | 'SLOW' | 'SPIKE'
  second: number
  node?: string
}

export interface TestResult {
  overall: Overall
  timeline: Second[]
}

export interface Change {
  kind: 'REMOVE' | 'ADD' | 'SWAP' | 'DISCONNECT' | 'CONNECT' | 'MOVE'
  /** The component that was added or removed. */
  node: string | null
  /** For a swap, the component it took the place of. */
  replaced: string | null
  connected: Design['links']
  disconnected: Design['links']
  /** The board after this change. */
  design: Design
}

export interface Step {
  change: Change
  before: number
  after: number
}

export type Grade = 'GREAT' | 'GOOD' | 'MISTAKE' | 'BLUNDER'

/** What a bottleneck did wrong. */
export type Reason = 'DOWN' | 'OVERLOADED' | 'SLOW' | 'BEHIND' | 'FAR' | 'WAITED' | 'UNFAIR' | 'MISSING' | 'ASTRAY' | 'TAKEN' | 'TWICE' | 'SPLIT' | 'OUTAGE'

export interface Review {
  bottleneck: {
    /** Empty if no component is to blame: for the distance, a lost region, or writes that nothing remembers. */
    components: string[]
    reason: Reason
    requests: number
    allRequests: number
    worstSecond: number
    startedBy: string | null
  } | null
  marks: { component: string; without: number | null; grade: Grade | null }[]
  best: Step | null
  stronger: { steps: Step[]; design: Design; score: number; cost: number } | null
}

export interface FinalResult extends TestResult {
  score: { total: number; stars: number; goalPoints: number; costPoints: number; failurePoints: number }
  lesson: string
  source: { title: string; url: string }
}

/** At a Solo level. */
export interface Submitted extends FinalResult {
  /** Opens the review of exactly this one. */
  attempt: number
}

/** The two kinds of match, as they are in every address. */
export type Mode = 'casual' | 'ranked'

/** A match that is going on. */
export interface OpenMatch {
  match: string
  mode: 'CASUAL' | 'RANKED'
}

export const addressOf = ({ match, mode }: OpenMatch) => `#/${mode.toLowerCase()}/${match}`

/** What to know before a match. */
export interface Lobby {
  /** The match this player is in, in either mode, if any. */
  open: OpenMatch | null
  /** The last one, if it was lost by being away. The reason is missing in old ones, which ran out of time. */
  missed: { id: string; opponent: string; reason: MatchResult['reason'] | null } | null
  /** The match with a Supply Crate that is still closed, if there is one. */
  crate: OpenMatch | null
  /** The search for a real player takes this long at most. */
  searchSeconds: number
  /** How long a player may be away from a real opponent. */
  graceSeconds: number
  readSeconds: number
  /** Components to pick before building, 0 if the case comes with them. */
  picks: number
  pickSeconds: number
  buildSeconds: number
  tests: number
  /** Points between two scores up to which the cheaper design wins. */
  tieWithin: number
  /** How many attacks each player chooses, 0 without an attack phase. */
  attacks: number
  attackSeconds: number
  /** Only in Ranked. */
  standing: {
    rating: number
    arena: number
    /** Opens the next arena. Missing in the last one. */
    upAt: number | null
    /** Drops the player one arena. Missing in the first one. */
    downAt: number | null
    /** The Solo level that opens Ranked. Missing once it has. */
    clearFirst: { id: string; number: number } | null
  } | null
}

/** One of the two designs of a match, and how it did in the final test. */
export interface Played extends TestResult {
  design: Design
  /** What counted, with the attacks if there were any. */
  total: number
  /** Of the design alone. */
  score: FinalResult['score']
  /** How it did against the other player's attacks. Missing without an attack phase. */
  attacked: (TestResult & { hits: Hit[]; points: number; most: number }) | null
}

/** Without a node it hits the traffic. */
export interface Attack {
  effect: 'KILL' | 'SLOW' | 'SPIKE' | 'HOT_KEY'
  node: string | null
}

/** An attack as it ran, from one second up to another. */
export interface Hit extends Attack {
  from: number
  to: number
  /** Share of requests that got a good answer meanwhile. */
  survived: number
}

/** What a player may pick in place of a basic part. */
export interface Variant {
  part: Part
  insteadOf: string
}

export interface MatchResult {
  outcome: 'WIN' | 'LOSS' | 'DRAW'
  reason: 'SCORE' | 'COST' | 'EVEN' | 'QUICK' | 'QUICK_EVEN' | 'TIME' | 'THEIR_TIME' | 'BOTH_TIME' | 'LEFT' | 'THEY_LEFT' | 'BOTH_LEFT'
  /** Missing if nothing was submitted. */
  you: Played | null
  opponent: Played | null
  lesson: string
  source: FinalResult['source']
  /** Earned with this match. */
  badge: string | null
  /** Earned with this match. What was in it is missing while it is closed. */
  crate: { variant: Variant | null } | null
  /** Only in Ranked. */
  rating: { before: number; after: number; arenaBefore: number; arenaAfter: number } | null
}

export interface Match {
  id: string
  /** WAIT is after submitting, until the other one has too. ATTACK is for choosing attacks. QUICK is the quick-fire round after a close match. */
  phase: 'READ' | 'PICK' | 'BUILD' | 'WAIT' | 'ATTACK' | 'QUICK' | 'OVER'
  /** Until this phase ends, by the clock of the server. */
  msLeft: number
  /** Whether the server knows that this player is there. */
  connected: boolean
  testsLeft: number
  /** Both ratings are from when the match began, and only there in Ranked. */
  rating: number | null
  /** Only in arenas where players pick components. The opponent's picks stay secret. */
  picking: { most: number; from: string[]; picks: string[]; variant: Variant | null } | null
  opponent: {
    name: string
    status: 'READING' | 'PICKING' | 'BUILDING' | 'TESTING' | 'DONE' | 'ATTACKING' | 'ANSWERING' | 'AWAY'
    rating: number | null
    /** While they are away: how long they have to come back. */
    msToReturn: number | null
  }
  problem: Level
  /** What this player submitted, until the match is over. */
  design: Design | null
  /** Only while it is time to choose attacks. */
  attack: { count: number; points: number; design: Design; options: Attack[]; chosen: Attack[]; ready: boolean } | null
  /** Missing without a quick-fire round. */
  quick: Quick | null
  /** Missing until the match is over. */
  result: MatchResult | null
}

export interface Quick {
  score: number
  opponentScore: number
  /** How many there will be. */
  questions: number
  /** Whether the last one asked takes answers now. */
  open: boolean
  asked: QuickQuestion[]
}

/** While a question is open, only the player's own answer is there. */
export interface QuickQuestion {
  question: string
  options: string[]
  yours: number | null
  theirs: number | null
  yourMs: number | null
  theirMs: number | null
  right: number | null
  why: string | null
  point: 'YOU' | 'THEM' | 'NOBODY' | null
}

/** The Daily Bug of one day, by the server's date in UTC. */
export interface Daily {
  day: string
  /** Its starting design is the broken board. */
  problem: Level
  options: string[]
  broken: TestResult
  /** Days solved in a row. */
  streak: number
  /** Missing until this player has answered. */
  outcome: DailyOutcome | null
}

export interface DailyOutcome {
  /** Places in the list of options. */
  choice: number
  best: number
  solved: boolean
  /** Of each option. */
  scores: number[]
  /** The board with the best fix. */
  fixed: TestResult & { design: Design }
  lesson: string
  source: FinalResult['source']
}

/** More than this would cover the board on a phone. */
const SHOWN_ISSUES = 2

/** Only players with an account may do this. */
export class SignInNeeded extends Error {}

async function call<T>(path: string, body?: unknown): Promise<T> {
  const response = await fetch(
    `/api${path}`,
    body ? { method: 'POST', headers: { 'Content-Type': 'application/json' }, body: JSON.stringify(body) } : undefined,
  )
  if (!response.ok) {
    const refusal = await response.json().catch(() => null)
    const issues: { code: string; message: string }[] = refusal?.issues ?? []
    if (!issues.length) throw new Error('The server did not answer. Try again.')
    if (issues[0].code === 'sign_in') throw new SignInNeeded(issues[0].message)
    const more = issues.length - SHOWN_ISSUES
    throw new Error(issues.slice(0, SHOWN_ISSUES).map((issue) => issue.message).join(' ') + (more > 0 ? ` Then ${more} more to fix.` : ''))
  }
  return response.json()
}

/** The name of whoever is signed in, or null for a guest. */
export interface Account {
  name: string | null
}

/** What another player is to this one. SENT and RECEIVED are requests nobody has answered yet. */
export type Relation = 'NONE' | 'YOU' | 'SENT' | 'RECEIVED' | 'FRIENDS'

export interface Friends {
  /** Friends and open requests, by name. */
  players: { name: string; relation: Relation; rating: number | null }[]
  /** From friends, not taken up yet. */
  challenges: { match: string; from: string }[]
}

export type BoardName = 'global' | 'friends' | 'college'

export interface Leaderboard {
  rows: { place: number; name: string; rating: number; you: boolean }[]
  /** Whether this player's own profile is private. */
  hidden: boolean
  /** This player's, if one is chosen. */
  college: string | null
}

/** A finished Casual match that someone else can play. */
export interface Challenge {
  /** Missing for a guest. */
  from: string | null
  yours: boolean
  /** This player's own match for it, if there is one. */
  played: string | null
  buildSeconds: number
  tests: number
  /** How it went for others. Only for whoever made it. */
  answers: { name: string | null; outcome: MatchResult['outcome']; score: number | null }[]
}

export interface Profile {
  name: string
  relation: Relation
  /** For anyone but its owner and their friends, a private profile has nothing below. */
  hidden: boolean
  college: string | null
  /** Missing without a finished Ranked match. */
  ranked: { rating: number; arena: number } | null
  /** Latest first. The id is only there in a player's own profile. */
  recent: {
    id: string | null
    mode: 'CASUAL' | 'RANKED'
    opponent: string
    outcome: MatchResult['outcome']
    score: number | null
    opponentScore: number | null
    ratingChange: number
  }[]
  /** What keeps going wrong, only in a player's own profile. */
  mistakes: {
    /** Latest matches that were looked at. */
    matches: number
    /** How many it takes to say anything. */
    fewest: number
    /** Missing if there are too few, or nothing showed up twice. The type is missing if no component is to blame. */
    most: { reason: Reason; type: string | null; times: number } | null
  } | null
  /** Only in a player's own profile. */
  settings: { college: string | null; colleges: { id: string; name: string }[] } | null
  progress: null | {
    xp: number
    /** Player level, starting at 1. */
    level: number
    /** XP earned since that level began. */
    levelXp: number
    xpPerLevel: number
    xpPerStar: number
    cleared: number
    levels: number
    stars: number
    mostStars: number
    badges: { id: string; earned: boolean }[]
  }
}

export const getProfile = () => call<Profile>('/profile')
export const getPlayer = (name: string) => call<Profile>(`/players/${encodeURIComponent(name)}`)
export const changeProfile = (hidden: boolean, college: string | null) => call<Profile>('/profile', { hidden, college })
export const getFriends = () => call<Friends>('/friends')
/** Asks, or says yes to someone who asked first. */
export const addFriend = (name: string) => call<Friends>('/friends', { name })
export const removeFriend = (name: string) => call<Friends>('/friends/remove', { name })
export const getLeaderboard = (board: BoardName) => call<Leaderboard>(`/leaderboard/${board}`)
export const getChallenge = (match: string) => call<Challenge>(`/challenge/${encodeURIComponent(match)}`)
export const playChallenge = (match: string) => call<OpenMatch>(`/challenge/${encodeURIComponent(match)}`, {})
export const sendChallenge = (match: string, name: string) => call<Challenge>(`/challenge/${encodeURIComponent(match)}/send`, { name })
export const getAccount = () => call<Account>('/account')
export const signUp = (name: string, password: string) => call<Account>('/account/sign-up', { name, password })
export const signIn = (name: string, password: string) => call<Account>('/account/sign-in', { name, password })
export const signOut = () => call<Account>('/account/sign-out', {})
export const getLevels = () => call<LevelSummary[]>('/levels')
export const getLevel = (id: string) => call<Level>(`/levels/${encodeURIComponent(id)}`)
export const testDesign = (id: string, design: Design) => call<TestResult>(`/levels/${encodeURIComponent(id)}/test`, design)
export const submitDesign = (id: string, design: Design) => call<Submitted>(`/levels/${encodeURIComponent(id)}/submit`, design)
/** What could be better about what was submitted. It takes the server longer than the result, so it is asked for on its own. */
export const reviewAttempt = (id: string, attempt: number) => call<Review>(`/levels/${encodeURIComponent(id)}/attempts/${attempt}/review`)
export const reviewMatch = (mode: Mode, id: string) => call<Review>(`/${mode}/${encodeURIComponent(id)}/review`)
export const getLobby = (mode: Mode) => call<Lobby>(`/${mode}`)
/** Comes before a search. The match this player is in, if there is one. */
export const joinSearch = (mode: Mode) => call<{ open: OpenMatch | null }>(`/${mode}/join`, {})
/** Against a saved design or a bot, without looking for a real player. */
export const startMatch = (mode: Mode) => call<OpenMatch>(`/${mode}`, {})
export const getMatch = (mode: Mode, id: string) => call<Match>(`/${mode}/${encodeURIComponent(id)}`)
export const pickInMatch = (mode: Mode, id: string, picks: string[]) => call<Match>(`/${mode}/${encodeURIComponent(id)}/pick`, { picks })
export const openCrate = (mode: Mode, id: string) => call<Match>(`/${mode}/${encodeURIComponent(id)}/crate`, {})
export const testInMatch = (mode: Mode, id: string, design: Design) => call<TestResult>(`/${mode}/${encodeURIComponent(id)}/test`, design)
export const submitInMatch = (mode: Mode, id: string, design: Design) => call<Match>(`/${mode}/${encodeURIComponent(id)}/submit`, design)
/** A connection that carries signals from the server. What they are about is always asked for separately. */
export const connect = (path: string) => new WebSocket(`${location.origin.replace(/^http/, 'ws')}/api/live/${path}`)
/** Saves the attacks chosen so far. Once ready they are final. */
export const attackInMatch = (mode: Mode, id: string, attacks: Attack[], ready: boolean) => call<Match>(`/${mode}/${encodeURIComponent(id)}/attack`, { attacks, ready })
export const answerInMatch = (mode: Mode, id: string, question: number, choice: number) => call<Match>(`/${mode}/${encodeURIComponent(id)}/answer`, { question, choice })
export const getDaily = () => call<Daily>('/daily')
export const answerDaily = (day: string, puzzle: string, option: number) => call<Daily>('/daily', { day, puzzle, option })
export const getSandbox = () => call<Sandbox>('/simulate')
export const simulate = (design: Design, traffic: Traffic, events: GameEvent[]) => call<TestResult>('/simulate', { design, traffic, events })
