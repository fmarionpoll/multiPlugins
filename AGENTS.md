# multiPlugins working instructions

Follow the always-applicable project rules in `.cursor/rules/`.

In particular, read `.cursor/rules/eclipse-builds.mdc`: the user handles compilation and builds in Eclipse. Do not run compilation, Maven commands (including tests), or other builds unless explicitly requested by the user. Source review and test edits may proceed without compiling or building.
