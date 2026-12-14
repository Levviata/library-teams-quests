# Original features

Things Reflib Quests has or does differently from FTB Quests 26.1.2 on purpose. Differences like these are not bugs when comparing the two. Each line names where to look in the code. This is the only document kept in the repository; it is updated only when asked.

- **Platform**: Minecraft 1.12.2 on Cleanroom only, built on the `reflib` library (`src/`). Party teams are a separate server-side mod (`reflibteams`, `/rteam`). `reflibdebug` is a development tool (local control port for scripting a client), not part of the mod.
- **Own theme**: dirt and grass panel texture, opaque stone map background, chevron dependency line texture (`QuestArt`, `Ui`). FTB's translucent map over the world is not copied. Decision by the user.
- **Upstream art from a player-supplied jar**: quest shapes and icons are read from an FTB Quests jar the player puts in `reflib-supplied/` (`reflib` `SuppliedAssets`, `QuestArt`). No FTB art is shipped.
- modern format exporting is no longer supported.
- **Persistent player tags**: everything about a player that has to last goes through `PlayerTags` (`model`), never the player entity's data or a capability. One file per player in the world save (`data/reflibquests/players/<uuid>.snbt`), written on every change, with the previous version kept as `.bak` and an unreadable file set aside as `.broken`. It survives relogging, respawning, death, dimension changes and server restarts, and offline players can be read and changed. Edit mode, paused progression and held rewards are kept there; new per-player state must be too.
- **Held rewards**: a player whose progression is paused (`/rquests pause_progression`) does not lose rewards. They are queued per player and per team (`RewardQueue`) and delivered on unpause, only while the player is in the team that earned them. FTB hands them out despite the pause.
