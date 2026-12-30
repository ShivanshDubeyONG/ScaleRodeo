export interface Story {
  title: string
  /** Who told it, and when. */
  source: string
  text: string
  url: string
}

/** Real stories in our own words, for reading. Each source was read in full, and nothing here goes beyond what it says. */
export const STORIES: Story[] = [
  {
    title: 'One server would do, nine are running',
    source: 'Nick Craver, Stack Overflow, 2016',
    text: 'On one day in February 2016, Stack Overflow answered 209 million web requests. A single web server could have carried the sites, which the team found out by accident more than once, and still nine were running. The spare ones cost money every day, and pay it back with room for busy hours, one that can break, and updates that go out server by server.',
    url: 'https://nickcraver.com/blog/2016/02/17/stack-overflow-the-architecture-2016-edition/',
  },
  {
    title: 'Fifty times the players',
    source: 'Luke Stone, Google Cloud, 2016',
    text: 'Pokémon GO was planned for a certain number of players, and for five times as many at the very most. It got fifty times as many, so engineers added capacity and swapped big parts of the system while millions were playing. Planning for more costs money for something that may never come, and planning for less means rebuilding in front of everyone.',
    url: 'https://cloud.google.com/blog/products/containers-kubernetes/bringing-pokemon-go-to-life-on-google-cloud',
  },
  {
    title: 'One wrong input',
    source: 'Amazon Web Services, 2017',
    text: 'Someone at Amazon wanted to take a few servers out of S3, its file storage, and got one input of the command wrong. More servers went away than planned, enough that two core systems had to start again from scratch, which the larger regions had not done for years. The tool was made slower after that and refuses to go below a minimum, because being quick was worth less than being hard to get wrong.',
    url: 'https://aws.amazon.com/message/41926/',
  },
  {
    title: '43 seconds, then 24 hours',
    source: 'Jason Warner, GitHub, 2018',
    text: 'GitHub lost the connection to its main data center for 43 seconds, which was enough for databases on the other coast to take over. Soon each side had writes that the other one missed, and the team could either be back quickly or keep every write safe. It chose the writes, and GitHub ran with limits for 24 hours and 11 minutes.',
    url: 'https://github.blog/2018-10-30-oct21-post-incident-analysis/',
  },
  {
    title: 'Pulling the plug on purpose',
    source: 'Krishelle Hardson-Hurley, Ross Delinger and Tong Pham, Dropbox, 2022',
    text: 'In November 2021, Dropbox unplugged its data center in San Jose for 30 minutes, and the service stayed up. An earlier try in Dallas had to stop after about four minutes, because services next door still needed something in the building that was dark. Practice like this takes years of work and carries a risk of its own, but it finds what a plan on paper misses.',
    url: 'https://dropbox.tech/infrastructure/disaster-readiness-test-failover-blackhole-sjc',
  },
  {
    title: 'The morning the cache was empty',
    source: 'Laura Nolan, Slack, 2022',
    text: 'A routine update at Slack kept replacing cache servers with empty ones just as the day got busiest, and the database got too slow to fill them again. Slack held back people who were only opening the app, so that those already inside could work. A cache saves a lot of work every day, but a system that counts on a full one is hard to start again.',
    url: 'https://slack.engineering/slacks-incident-on-2-22-22/',
  },
]
