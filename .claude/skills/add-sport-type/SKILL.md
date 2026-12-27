---
name: add-sport-type
description: Use when you add a sport, or give a sport a new format, rule or statistic.
---

# Adding a sport

The compiler and the tests name nearly every place a sport needs, so this page does not list them. It says what to settle first, where to start, and what neither of them sees.

## Settle first

Ask whoever wants the sport. Each answer has one home.

- **Formats, and who plays them.** Teams or single players, and a largest team size only where the name itself says it: doubles is two. They go in the sport's format enum. A sport may have no formats.
- **The kind of score.** Points, sets or tennis: the sport's value in `SportType`. A sport of an existing kind needs no code, table or schema for scores.
- **Rules a game may have,** such as periods or best of. Every rule may stay empty, which means that nobody chose. The format is required and never changes. A number is a `PositiveInt` in the schema's inputs.
- **Statistics.** Few enough for somebody beside the game to count. Which are entered, which are calculated, which may not exceed another, and by which players are ranked. The entity's `SHEET` holds the entered ones and the limits between them; its `recalculate()` works out the rest.

Choose the names with care: leagues and series store those of the sport, its formats and its rules, so a later rename loses what is stored.

## The way to work

Read a finished sport first: search `src` for `soccer`, in any case. It is scored in points and has one table of statistics. Read another where yours differs: volleyball for sets and a calculated statistic, tennis for single players, baseball for no formats and several tables of statistics.

Build in two halves, the game first, because statistics belong to a game.

1. **The game.** Add the value to `SportType`, compile, and follow the errors. They come in waves, so go on until the tests compile too. Then run the conventions tests and follow them into the schema, the inputs and the migration. One stays red until the second half: every sport needs a category of statistics.
2. **The statistics.** Add a value to `StatCategory` for each table, and go the same way.

For a new format, rule or statistic, start at the enum, the settings or the `SHEET` instead.

**Green conventions tests are not the end.** They do not see an entered statistic lost on its way to the answer, or a game that cannot be deleted because of its settings. The other tests under Commands do.

A sport needs nothing of its own for permissions, saving scores, live events, leagues, series, calendars or removing a player. General tests walk every sport through its settings and every category through its statistics. Write a test only for what the sport does and no other sport does.

At the end, search for the finished sport once more. Every file that names it names yours too, or you can say why not.

## What nothing checks

- **The kind of score.** With the wrong one, nobody can enter the score they have. Give the sport a line in `GameScoreIntegrationTest`.
- **A limit between two statistics that nobody wrote down.** Once it is in the `SHEET`, a test asks for the table's check. Nothing asks for the limit itself, notices one written the wrong way round, or asks for its sentence in the schema's description. Add its cases to `StatRuleCheckerTest`.
- **A calculated statistic.** It may be wrong, or 0 where nothing was entered and it should be empty. Add its case to `StatisticRecalculateTest`. The general tests read back only what is entered, so also check that the calculated one arrives in the answer.
- **`NOT NULL` on the format** in the migration's table of the sport's settings.
- **Descriptions in `game.graphqls` that name sports as examples,** where they say which are played by teams and which by single players.

## Commands

The tests need Docker.

```bash
./gradlew compileJava compileTestJava
./gradlew conventionsTest
./gradlew test --tests '*GameMetadata*' --tests '*GameDefaults*' --tests '*ParticipationRule*' --tests '*GameRepositoryTest' --tests '*GameScore*'
./gradlew test --tests '*Stat*'    # the statistics
```
