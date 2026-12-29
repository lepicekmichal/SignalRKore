# SignalRKore

Kotlin Multiplatform client for ASP.NET Core SignalR. Java 8 bytecode and Android minSdk 21 have to stay supported.

## Code

- Make a change look like the code around it. Reread the whole diff with that in mind before presenting it.
- Keep existing visibility, `suspend` and parameters. If a fix seems to need changing them, look for a design that doesn't.
- Keep state private in the class that owns the behaviour, in the form its neighbours use, and expose a named function. No lone mutable property set from another class.
- Reuse existing patterns and naming before adding a wrapper class or a new convention. Don't thread flags through several functions.
- Leave comments out of code and tests, use clear names instead.
- Explain a thing once in the docs, in the guide where it fits best. Elsewhere use one line or a link.

## Tests

- Write the failing test first. Integration tests in `jvmTest` build on `HubTest`.
- Before replacing code, find out why it was written that way with `git log -S`, and test the behaviour it guaranteed too. Those tests have to pass on the old code as well.
- Give a new theme its own test file, with helpers at the top and no copied setup.
- Tests are concurrent, so run the JVM suite several times. Find the cause of a flaky failure instead of rerunning past it.
- The full test command is in `.github/workflows/tests.yml`.

## Commits

- One commit per feature or fix, with cleanups and reverted attempts folded in before it reaches `main`. Rewrite only commits that aren't pushed.
- Short lowercase message, with a body explaining the problem when useful.
- No AI attribution in commits, pull requests or branch names.
