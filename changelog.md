# version 1.0.0

### Mods

!Renamed for real
- Reflib Quests -> Referred Quests
- Reflib Teams -> Referred Teams
- Reflib -> Reference Library (descriptions fixed too)

Updated Cleanroom to 0.7.18-alpha

### Tasks

Added
- Task Screen (1x1, 3x3, 5x5, 7x7) -> a wall of screens that shows a task and takes items for it
- Task Screen Configurator -> bind it to a screen to configure it
- Task Screen Only (item task option) -> items can only be handed in through a Task Screen
- Custom task API for mods and GroovyScript -> push progress from code, tasks are identified by ID, has a Max Progress field in the editor
- Copy Task for all task types, replaces the old item only "Copy this Task"

Observation
- Can now see liquids (still and flowing both count)
- New All Fluids match list mode, shares the Fluid selector's list (fluids without a block are hidden)
- Block ID tasks that name a liquid block see it, water/flowing_water and lava/flowing_lava count as the same liquid
- Block trace no longer goes through Entity.rayTrace

Item list
- Ore dictionary entries are a single entry now
- Removed the shown item cap, the list is cached on load instead (Better Builders Wand and friends were missing from the catalog)

Stage tasks and rewards
- Use the Game Stages API (optional)
- Without Game Stages they don't work and their rows in the add menu are greyed out
- Vanilla player tags no longer count

### Rewards

Added
- Copy and paste rewards, table rewards too
- Loot crate presets -> tables titled common, uncommon, rare, epic or legendary and converted to a loot crate get their matching preset (color, passive/monster/boss drop weights, glow for legendary only)
- Reworked loot crate texture
- Emergency items -> the ender chest button of the quest book lets players claim a list of items you pick in Book Settings

Emergency items
- Every entry has its own timer and they run in parallel
- General cooldown for entries without a timer of their own
- Messages go in the footer instead of the chat

Tweaked
- Choice rewards open their menus one after another, Back or Esc returns to Rewards
- Weight panels of the table edit menu use proper Minecraft styled panels instead of the glass pane look
- Table edit "[+]" context menu uses the theme and looks like the other context menus

Fix
- Reward table titles shown in the quest panel
- Held rewards (paused) being told as claimed by Claim All

### Editor

Added
- Dependency lines are edited like osu!lazer sliders -> any number of control points, Linear, Bezier, Perfect curve, B-spline (degree 4), and the start and end points can be dragged around too (read dependency-line-editor.patch for the full controls)
- Move quests, images and links between chapters
- Linked quests can be moved
- Text creation -> inside the task type context menu, below "Image", with Image Text Properties
- ID button for all selectors -> type in the class name, registry name, etc yourself
- Check Dependencies on Load (Book Settings) -> loops and chains over 1000 go to the log and /rquests problems, no quest is touched
- Paintings (vanilla and probably modded) show up when embedded in descriptions
- Animated textures in descriptions are animated now, interpolation included
- Entry line texture theme entry (cobblestone, 1 px) for the lines in the reward table lists and the item list

Tweaked
- Options menu colors reworked, and they have keys in custom themes now
- Image values open the image selector, the Image button is gone
- "Image Location" renamed to "Image", default is minecraft:bust
- Insert Quest uses the new search menu, with more features
- Quick Edit Properties menus stay open after a pick, until you click outside or press Esc
- Info box tooltips wrap at half of the scaled screen width
- Edit File screen accepts with Shift + Enter, like the reward tables
- Valid Items grid has the same padding on every side
- Context menu padding evened around separators
- Convert to Ore Dictionary stays in the same section as the other task options
- Quest book icon sits below FTB Quests' icon when FTB mods are installed

Fix
- New dependency line points not being saved
- Make Task Icon the Quest Icon now uses the actual icon of the task
- Preview box slots of the other selectors
- Hover highlight
- Grid scale tip
- Copy button and per row copies are useful now

### Localization

Proper l18n system
- Everyone sees and edits the quest book in their own language (the editing language option is gone, it's your current language)
- New Fallback Locale and Locale Override options
- Text the fallback locale is missing gets a full red tint for editors and is not written to the fallback file until it's edited in that language
- Carried text and its source language are saved in quests/carried_text.json5, so it survives restarts
- Confirming an edit without changing a letter also clears the tint, it counts as translated
- Quest title tint fits the text, not the panel
- Undo and redo bring the tint back and forth with the text
- Restyling a text box doesn't count as editing its words

### Commands

Added
- /rquests editing_mode
- /rquests pause_progression -> rewards earned while paused are held and handed out on unpause (only while you're in the team that earned them)
- /rquests open_book
- /rquests change_progress
- /rquests clear_item_display_cache
- /rquests held_rewards list, give, discard
- /rquests export_reward_table_to_chest and import_reward_table_from_chest
- /rquests generate_chapter -> now has sources (the entire creative list, your inventory, or a chest)

Fix
- Export messages for Save Now [to Server] and /rq export actually say what happened now

### Player interface

Added
- Rebindable book hotkeys (search, preferences, recenter, zoom, next and previous chapter, select all, select none, copy, paste, toggle crosshairs, delete selected, extended info while held)
- Cycle Pinned Tracker key (unbound by default, shows a toast with the mode)
- Quest editor permission node, edit mode is decided by the server
- Quest edits you haven't sent are sent before edit mode switches off
- Refused edits show their message in the changelog

Tweaked
- chapterCompleted fires only for the quest that completes the chapter
- Locked books for teams are locked for every member
- Lock toast wraps properly

Fix
- Possible crash
- A key you unbound still sending input
- Detection cadence reloading
- Stale edit permission (the client is told when op or permission changes)
- Timer dialog buttons and text
- Custom emergency timers not being saved, and the "claim" button using the general timer

### Security and reliability

!The long part. Mostly network and service denial problems, plus reliability. Full details in docs/security-and-reliability.md

- Network limits for what clients send to the server, configurable in config/reflib_net.properties (written with defaults on first start)
- Per operation limits in config/reflibquests/limits.properties
- Reward delivery is journaled -> a crash can't eat rewards, items and XP are at least once, commands wait for you to decide with /rquests held_rewards
- Cycles, nesting deeper than 8 and choices inside a table are logged and the player is told, not retried
- Repeatable quests are per player -> same team progress, each member has their own cooldown, nobody's unclaimed rewards are lost when it repeats
- Quest Book on death (drop_book_on_death off) is written to the player's file the moment they die, so a crash gives a second book, never none
- Unreadable progress files are set aside as *.broken and the .bak is tried, files with skipped entries are copied to *.invalid first
- Completion limit check walks completed quests instead of the whole book
- Persistent player tags -> one file per player in the world save, works for offline players too. Edit mode, paused progression and held rewards live there

### General

Added
- Zip backups with a limit of 10 files
- A backup is made when converting an FTB Quests book to this mod's format
- New README with the feature list and a note on importing and exporting

Importing FTB Quests 26.1.2 books will not be maintained, 1.12.2 is the one that comes out more accurate
Exporting is in the 1.12.2 FTB Quests format, original features are stripped

# Version 0.9.0 (beta)
Initial beta release
