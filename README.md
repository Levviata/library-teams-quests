
# Referred Quests

<div align="center">
  <img src="https://github.com/Levviata/library-teams-quests/blob/432315be8355029b7c6a55a9e552048f24a50813/referquests-icon.png" width="30%">
</div>


A 1.12.2 Cleanroom quest mod that takes features and visuals from FTB Quests 1.12.2 and 26.1.2 with my original LevviataInc features in the mix.

Assets are supplied by FTB [Quests](https://www.curseforge.com/minecraft/mc-mods/ftb-quests-forge/files/all?page=1&pageSize=20&version=26.1.2&gameVersionTypeId=6&showAlphaFiles=hide) and [Library](https://www.curseforge.com/minecraft/mc-mods/ftb-library-forge/files/all?page=1&pageSize=20&version=26.1.2&gameVersionTypeId=6&showAlphaFiles=hide) for 26.1.2. Put their jar inside .minecraft/reflib-supplied (".minecraft" is usually the folder of the instance if you can't find it), the mod depends on these.

<details>
 <summary><h2>Features</h2></summary>
    <em>from commit 22b3079e99894c2fda247203836de4eb2e34eb10 (1.0.0)</em>
  <ul>
    <li>Ecosystem
      <ul>
        <li>Minecraft 1.12.2 Cleanroom</li>
        <li>Reference Library, Referred Quests and Referred Teams</li>
        <li>Game Stages API support (optional)</li>
        <li>Custom task API for mods and GroovyScript</li> (new)
      </ul>
    </li>
    <li>Tasks types
      <ul>
        <li>Item, with Item List, NBT Mode, Ignore Damage and Ignore Metadata</li> (new options)
        <li>Task Screen Only option for item tasks</li> (new)
        <li>Fluid</li>
        <li>Forge Energy</li>
        <li>XP Levels</li>
        <li>Checkmark</li>
        <li>Advancement, including criteria</li>
        <li>Kill Entity</li>
        <li>Location</li>
        <li>Visit Dimension</li>
        <li>Visit Biome</li>
        <li>Find Structure (vanilla and HBM NTM:CE)</li>
        <li>Observation, including liquids and the All Fluids match list</li>
        <li>Interaction</li>
        <li>Stat</li>
        <li>Stage (needs Game Stages)</li>
        <li>Custom, with ID and Max Progress</li>
        <li>Copy Task for every task type</li>
      </ul>
    </li>
    <li>Task Screens
      <ul>
        <li>Task Screen in 1x1, 3x3, 5x5 and 7x7, shows a task and takes items for it</li>
        <li>Task Screen Configurator</li>
      </ul>
    </li>
    <li>Rewards types
      <ul>
        <li>Item</li>
        <li>Choice</li>
        <li>Random</li>
        <li>Loot</li>
        <li>All Table</li>
        <li>Command</li>
        <li>XP</li>
        <li>XP Levels</li>
        <li>Advancement</li>
        <li>Toast</li>
        <li>Stage (needs Game Stages)</li>
        <li>Custom</li>
        <li>Copy and paste rewards, table rewards too</li> (new)
      </ul>
    </li>
    <li>Reward tables and crates
      <ul>
        <li>Reward table editor</li>
        <li>Weight groups</li> (new)
        <li>Empty weight and loot size</li>
        <li>Loot crates, including drops from mobs and bosses</li>
        <li>Loot crate presets (common, uncommon, rare, epic, legendary)</li> (new)
        <li>Export and import reward tables from a chest</li>
      </ul>
    </li>
    <li>Quest rules
      <ul>
        <li>Dependencies (all/one, completed/started, minimum required)</li>
        <li>Max completable dependents</li>
        <li>Linear and flexible progression</li>
        <li>Sequential tasks</li>
        <li>Repeatable quests with cooldown, per player (same team progress, own cooldown for each member)</li> (new)
        <li>Optional quests</li>
        <li>Visibility and hiding options</li>
        <li>Reward auto-claim controls</li>
        <li>Pause progression, rewards earned while paused are held</li> (new)
        <li>Check Dependencies on Load</li> (new)
      </ul>
    </li>
    <li>Editor
      <ul>
        <li>Chapters and chapter groups</li> (chapters can also be embedded inside a chapter group)
        <li>Quest, chapter, book and image properties</li>
        <li>10 quest shapes, size and icon scaling</li>
        <li>Description editor with rich text, page breaks, text creation, paintings and animated textures</li>
        <li>Dependency lines edited like osu!lazer sliders: any number of control points, Linear, Bezier, Perfect curve and B-spline</li> (new)
        <li>Visual presets</li>
        <li>Linked quests</li>
        <li>Move quests, images and links between chapters</li> (new)
        <li>Chapter images with text, click actions, position lock and layering</li>
        <li>Grid with adjustable scale and snapping</li>
        <li>Box selection, multi-move and copy/paste</li>
        <li>Undo, redo and history changelog</li>
        <li>Tags</li>
        <li>Editor permission node, edit mode is decided by the server</li>
      </ul>
    </li>
    <li>Selectors
      <ul>
        <li>Item, fluid and image</li>
        <li>Entity, dimension, biome and structure</li> (dimension, biome, and structure are new)
        <li>Advancement and criterion</li> (new)
        <li>Ore dictionary</li> (new)
        <li>Search, sorting and ID entry</li> (sorting and ID button are new)
      </ul>
    </li>
    <li>Localization
      <ul>
        <li>Everyone sees and edits the quest book in their own language</li> (new)
        <li>Fallback Locale and Locale Override</li> (new)
        <li>Red tint on text the fallback locale is missing, for editors</li> (new)
        <li>Carried text saved in quests/carried_text.json5</li> (new)
      </ul>
    </li>
    <li>Player interface
      <ul>
        <li>Quest book item, key binding and inventory button</li>
        <li>Chapter sidebar</li>
        <li>Quest search</li>
        <li>Pinned quest tracker and auto-pin, with a key to cycle its mode</li>
        <li>Claim all</li>
        <li>Emergency items, claimed from the ender chest button of the quest book</li> (new)
        <li>Completion toasts and alert marks</li>
        <li>JEI recipe view</li>
        <li>Player preferences</li>
        <li>Rebindable book hotkeys</li>
        <li>Key reference panel</li>
      </ul>
    </li>
    <li>Themes
      <ul>
        <li>Built-in and custom themes</li>
        <li>In-game theme editor</li>
        <li>Player, quest book and resource pack themes</li>
        <li>Styling by quest ID or tag</li>
      </ul>
    </li>
    <li>Import
      <ul>
        <li>FTB Quests 26.1.2 books</li>
        <li>FTB Quests 1.12.2 books</li>
      </ul>
    </li>
    <li>Teams
      <ul>
        <li>Party create, invite, join, leave, kick, disband, info, list and invites</li>
        <li>Shared quest progress</li>
      </ul>
    </li>
    <li>Commands
      <ul>
        <li><code>/rquests</code> for list, info, check, submit, claim, complete, reset, reload, lock, block rewards, problems and export</li>
        <li><code>/rquests</code> editing_mode, pause_progression, open_book, change_progress, clear_item_display_cache and held_rewards (list, give, discard)</li>
        <li>Export and import reward tables to and from a chest</li>
        <li>Delete empty reward tables</li>
        <li>Generate a chapter from the entire creative list, your inventory or a chest</li>
      </ul>
    </li>
    <li>Security and reliability
      <ul>
        <li>Network limits for what clients send, and per operation limits (both configurable)</li>
        <li>Journaled reward delivery, a crash can't eat rewards</li>
        <li>Quest book on death is saved the moment you die</li>
        <li>Broken progress files are set aside and the backup is tried</li>
        <li>Persistent player tags, one file per player, works for offline players too</li> (new)
        <li>Zip backups with a limit of 10 files</li>
      </ul>
    </li>
  </ul>
    "new" as in original features that only this mod has.
</details>
<details>
 <summary><h2>Importing and Exporting</h2></summary>
    Importing FTB Quest 1.12.2 and 26.1.2 quest books are supported, 26.1.2 importing will not be maintained.
    <p></p>BEFORE IMPORTING, back up your files because this is a destructive action (the format is changed to this mod's)
    <p></p>To import, put your quest book files at config/reflibquests.
    <br><br>
    <p></p> To export, run /rquests export (or /rq export) with cheats enabled. Save Now (to Server) also exports your quest book (needs Edit Mode on).
    <p></p> The book will be in 1.12.2 FTB Quest format (though all original features are stripped) to "config/reflibquests/quests/" or "config/reflibquests/"
</details>


# Referred Teams (reflibteams)

<div align="center">
  <img src="https://github.com/Levviata/library-teams-quests/blob/432315be8355029b7c6a55a9e552048f24a50813/referteams-icon.png" width="27%">
</div>


Party teams that depends on Reference Library. Server side only.

Mod id `reflibteams`, version 1.0.0, Minecraft 1.12.2 Cleanroom. Needs [Reference Library](README-library.md) (API level 3). Players don't need it installed, it works on the server alone.

## What it does
It installs itself as the team provider of reflib, so every mod that asks reflib for teams (Referred Quests uses it for shared quest progress) now sees parties instead of everybody being alone. If another mod already provides teams, it logs it and steps aside.

## Parties
- Create a party, invite players, join, leave, kick, disband, info, list and invites.
- Names are 3 to 24 characters, the owner is the creator, and invites last 5 minutes.
- Largest party size is configurable (default 8, from 2 to 64, owner included).
- Party members share the quest progress (the shared progress is handled by Referred Quests).

## Command
`/rteam` (alias `/party`), usable by every player, no op needed.

```
/rteam create <name>
/rteam invite <player>
/rteam join <party>
/rteam leave
/rteam kick <player>
/rteam disband
/rteam info
/rteam list
/rteam invites
```

Player names autocomplete on `invite` and `kick`.

## Files and config
- Parties are saved in the world at `data/reflibteams/parties.snbt`, written on server stop and every 30 seconds when something changed.
- A file that can't be read is not touched, the server starts with no parties and says so in the log.
- Config: `maxMembers` (default 8).

# Reference Library (reflib)

<div align="center">
  <img src="https://github.com/Levviata/library-teams-quests/blob/432315be8355029b7c6a55a9e552048f24a50813/referlib-icon.png" width="30%">
</div>

Shared infrastructure library for 1.12.2 Cleanroom reimplementations of modern mods (only reference is taken). It is the base that Referred Quests and Referred Teams are built on, and it is the one mod the others have to find first.

## License (all)
LGPL-2.1-only. Author: Levviata.

### disclaimer
No code, assets, or anything else proprietary and copyrighted by FTB is shipped. You supply their assets under .minecraft/reflib-supplied and they are used in the code.
