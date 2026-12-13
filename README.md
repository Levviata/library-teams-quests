A 1.12.2 Cleanroom quest mod that takes features and visuals from FTB Quests 1.12.2 and 26.1.2 with my original LevviataInc features in the mix.

Assets are supplied by FTB [Quests](https://www.curseforge.com/minecraft/mc-mods/ftb-quests-forge/files/all?page=1&pageSize=20&version=26.1.2&gameVersionTypeId=6&showAlphaFiles=hide) and [Library](https://www.curseforge.com/minecraft/mc-mods/ftb-library-forge/files/all?page=1&pageSize=20&version=26.1.2&gameVersionTypeId=6&showAlphaFiles=hide) for 26.1.2. Put their jar inside .minecraft/reflib-supplied (".minecraft" is usually the folder of the instance if you can't find it), otherwise you won't get the full picture, visually at least.

<details>
 <summary><h2>Features</h2></summary>
    <em>from commit 17a519a3f98c20b9c760a8ac1ea42036d1adc7ca</em>
  <ul>
    <li>Ecosystem
      <ul>
        <li>Minecraft 1.12.2 Cleanroom</li>
        <li>Reflib library, Reflib Quests and Reflib Teams</li>
      </ul>
    </li>
    <li>Tasks types
      <ul>
        <li>Item, with Item List, NBT Mode, Ignore Damage and Ignore Metadata</li> (new options)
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
        <li>Observation</li>
        <li>Interaction</li>
        <li>Stat</li>
        <li>Stage</li>
        <li>Custom</li>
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
        <li>Stage</li>
        <li>Custom</li>
      </ul>
    </li>
    <li>Reward tables and crates
      <ul>
        <li>Reward table editor</li>
        <li>Weight groups</li> (new)
        <li>Empty weight and loot size</li>
        <li>Loot crates, including drops from mobs and bosses</li>
      </ul>
    </li>
    <li>Quest rules
      <ul>
        <li>Dependencies (all/one, completed/started, minimum required)</li>
        <li>Max completable dependents</li>
        <li>Linear and flexible progression</li>
        <li>Sequential tasks</li>
        <li>Repeatable quests with cooldown</li>
        <li>Optional quests</li>
        <li>Visibility and hiding options</li>
        <li>Reward auto-claim controls</li>
      </ul>
    </li>
    <li>Editor
      <ul>
        <li>Chapters and chapter groups</li> (chapters can also be embedded inside a chapter group)
        <li>Quest, chapter, book and image properties</li>
        <li>10 quest shapes, size and icon scaling</li>
        <li>Description editor with rich text and page breaks</li>
        <li>Bezier dependency lines</li>
        <li>Visual presets</li>
        <li>Linked quests</li>
        <li>Chapter images with text, click actions, position lock and layering</li>
        <li>Grid with adjustable scale and snapping</li>
        <li>Box selection, multi-move and copy/paste</li>
        <li>Undo, redo and history changelog</li>
        <li>Tags</li>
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
    <li>Player interface
      <ul>
        <li>Quest book item, key binding and inventory button</li>
        <li>Chapter sidebar</li>
        <li>Quest search</li>
        <li>Pinned quest tracker and auto-pin</li>
        <li>Claim all</li>
        <li>Completion toasts and alert marks</li>
        <li>JEI recipe view</li>
        <li>Player preferences</li>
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
        <li>Delete empty reward tables</li>
        <li>Generate a chapter with all items</li>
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

### disclaimer
no code, assets, or anything else proprietary and copyrighted by FTB is shipped. You supply their assets under .minecraft/reflib-supplied, and they grabbed by our code. Remove the jar and their assets are not available, simple right.

is meddling with the quest files themselves outside copyright? probably, who knows.
