#!/usr/bin/env python3
"""Builds the static Javadoc-style site for Levviata/quests into the folder given as argv[1] (default ./javadoc). Content is hand-curated from the sources of Levviata/quests."""
import html, json, os, re

import sys
OUT = sys.argv[1] if len(sys.argv) > 1 else "javadoc"
REPO = "https://github.com/Levviata/quests"
BLOB = REPO + "/blob/main/"
Q = "reflibquests/src/main/java/com/levviata/reflibquests/"
R = "src/main/java/com/levviata/reflib/"

NAV = [
    ("index.html", "Overview"),
    ("quests-api.html", "Quest API"),
    ("quests-events.html", "Events"),
    ("groovy.html", "GroovyScript"),
    ("reflib.html", "Reflib library"),
    ("mods.html", "Mods"),
    ("reference.html", "Commands"),
]

SIDE = [
    ("Guide", [("index.html", "Overview"), ("groovy.html", "GroovyScript guide"), ("mods.html", "The four mods"),
               ("reference.html", "Commands &amp; config")]),
    ("Quests API", [("quests-api.html", "QuestApi"), ("quests-events.html", "QuestEvents"),
                                         ("quests-events.html#base", "· Base", True), ("quests-events.html#TaskProgress", "· TaskProgress", True),
                                         ("quests-events.html#QuestStarted", "· QuestStarted", True),
                                         ("quests-events.html#QuestCompleted", "· QuestCompleted", True),
                                         ("quests-events.html#ChapterCompleted", "· ChapterCompleted", True),
                                         ("quests-events.html#CustomTaskCheck", "· CustomTaskCheck", True),
                                         ("quests-events.html#CustomReward", "· CustomReward", True),
                                         ("quests-events.html#RewardClaimPre", "· RewardClaimPre", True),
                                         ("quests-events.html#RewardItemGrant", "· RewardItemGrant", True),
                                         ("quests-events.html#LootCrateOpen", "· LootCrateOpen", True)]),
    ("Reflib API", [("reflib.html", "Library overview"), ("reflib.html#ReflibApi", "ReflibApi"), ("reflib.html#ReflibProjects", "ReflibProjects"),
                                  ("reflib.html#Integrations", "Integrations"), ("reflib.html#Teams", "Teams"),
                                  ("reflib.html#TeamProvider", "TeamProvider"), ("reflib.html#ReflibChannel", "ReflibChannel"),
                                  ("reflib.html#MessageLimit", "MessageLimit"), ("reflib.html#DataNode", "DataNode"),
                                  ("reflib.html#Snbt", "Snbt"), ("reflib.html#DataFiles", "DataFiles"),
                                  ("reflib.html#DataUpgrader", "DataUpgrader"), ("reflib.html#NbtBridge", "NbtBridge"),
                                  ("reflib.html#SuppliedAssets", "SuppliedAssets"), ("reflib.html#DirtyTracker", "DirtyTracker")]),
]

INDEX = []  # search entries: {n: name, k: kind, p: page, d: description}


def esc(s):
    return html.escape(s, quote=False)


KW = r"\b(public|static|final|abstract|class|interface|record|void|boolean|long|int|double|float|extends|implements|throws|new|return|sealed|default|import|def|if|else)\b"


def hl(code):
    """Very small syntax highlighter for Java/Groovy snippets."""
    out = []
    for line in code.split("\n"):
        # split off // comments
        m = re.search(r"//.*$", line)
        cm = ""
        if m:
            cm = '<span class="cm">' + esc(m.group(0)) + "</span>"
            line = line[:m.start()]
        t = esc(line)
        t = re.sub(r"(&quot;.*?&quot;|&#x27;.*?&#x27;|\"[^\"]*\"|'[^']*')", r'<span class="str">\1</span>', t)
        t = re.sub(KW, r'<span class="kw">\1</span>', t)
        t = re.sub(r"\b([A-Z][A-Za-z0-9_]+)\b(?![^<]*</span>)", r'<span class="ty">\1</span>', t)
        out.append(t + cm)
    return "\n".join(out)


def pre(code):
    return "<pre><code>" + hl(code.strip("\n")) + "</code></pre>"


def link(cls):
    """Cross-reference a class name to its anchor."""
    table = {
        "QuestApi": "quests-api.html", "QuestEvents": "quests-events.html",
    }
    return table.get(cls, "#")


def member(anchor, sig, desc, params=None, returns=None, throws=None, extra="", kind="method", owner="", page=""):
    dl = ""
    if params:
        dl += "<dt>Parameters</dt>" + "".join(f"<dd><code>{esc(n)}</code> — {d}</dd>" for n, d in params)
    if returns:
        dl += f"<dt>Returns</dt><dd>{returns}</dd>"
    if throws:
        dl += "<dt>Throws</dt>" + "".join(f"<dd><code>{esc(n)}</code> — {d}</dd>" for n, d in throws)
    if anchor and page:
        INDEX.append({"n": (owner + "." if owner else "") + re.sub(r"\(.*", "()", anchor) if False else anchor,
                      "k": kind, "p": f"{page}#{anchor}", "d": re.sub("<[^>]+>", "", desc)[:110]})
    aid = f' id="{anchor}"' if anchor else ""
    return (f'<div class="member"{aid}><div class="sg">{hl(sig)}</div>'
            f'<div class="bd"><p>{desc}</p>{extra}<dl>{dl}</dl></div></div>')


def table(head, rows):
    h = "".join(f"<th>{c}</th>" for c in head)
    b = "".join("<tr>" + "".join(f"<td{' class=\"sig\"' if i == 0 and sigcol else ''}>{c}</td>" for i, c in enumerate(r)) + "</tr>"
                for r in rows for sigcol in [False])
    return f"<table><tr>{h}</tr>{b}</table>"


def src(path):
    return f'<a class="src" href="{BLOB}{path}">View source ↗</a>'


def page(fname, title, body, active=None, depth_note=""):
    nav = "".join(f'<a href="{h}" class="{"on" if h == (active or fname) else ""}">{t}</a>' for h, t in NAV)
    side = ""
    for head, items in SIDE:
        side += f"<h4>{head}</h4>"
        for it in items:
            href, label = it[0], it[1]
            sub = len(it) > 2
            cls = ("sub " if sub else "") + ("on" if href == fname else "")
            side += f'<a class="{cls.strip()}" href="{href}">{label}</a>'
    doc = f"""<!DOCTYPE html>
<html lang="en"><head><meta charset="utf-8"><meta name="viewport" content="width=device-width,initial-scale=1">
<title>{re.sub('<[^>]+>', '', title)} · Referred Quests API</title>
<link rel="icon" type="image/png" sizes="16x16" href="assets/icon_16x16.png"><link rel="icon" type="image/png" sizes="32x32" href="assets/icon_32x32.png">
<link rel="stylesheet" href="assets/style.css">
<script>try{{document.documentElement.dataset.theme=localStorage.getItem("rq-theme")||"mc"}}catch(e){{document.documentElement.dataset.theme="mc"}}</script></head><body>
<header class="top"><a class="brand" href="index.html"><span class="logo"></span><span class="t">Referred Quests</span><span class="s">API docs</span></a>
<div class="grow"></div><input id="q" type="search" placeholder="Search API... ( / )" autocomplete="off"><button id="theme" class="mcbtn" type="button" title="Switch between the Minecraft and One Color themes">Theme: Minecraft</button><div id="hits"></div></header>
<div class="layout"><aside class="side">{side}</aside><main>{body}</main></div>
<footer>Generated from the source of <a href="{REPO}">Levviata/quests</a> (branch main) · LGPL-2.1-only · Minecraft 1.12.2 (Cleanroom/Forge)<br>
Not an official Minecraft product. Not approved by or associated with Mojang or Microsoft.</footer>
<script src="assets/search-index.js"></script><script src="assets/search.js"></script></body></html>"""
    with open(os.path.join(OUT, fname), "w", encoding="utf-8") as f:
        f.write(doc)


# --------------------------------------------------------------------------- index
def build_index():
    body = f"""
<h1>Referred Quests — API documentation</h1>
<p class="lead">Reference for the public Java API, the Forge events, the GroovyScript bridge and the four mods of the
<a href="{REPO}">Levviata/quests</a> repository: <b>Reference Library</b>, <b>Referred Quests</b>, <b>Referred Teams</b> and
<b>Reflib Debug Control</b>.</p>

<div class="cards">
<a class="card" href="quests-api.html"><b>QuestApi</b><span>Push, add and read the progress of custom tasks from code or scripts.</span></a>
<a class="card" href="quests-events.html"><b>QuestEvents</b><span>Nine Forge events: progress, completion, custom tasks, reward claims, loot crates.</span></a>
<a class="card" href="groovy.html"><b>GroovyScript guide</b><span>Listen to events and drive custom tasks from <code>.groovy</code> scripts.</span></a>
<a class="card" href="reflib.html"><b>Reflib library</b><span>Network channel, data model, SNBT, teams, integrations, supplied assets.</span></a>
<a class="card" href="mods.html"><b>The four mods</b><span>Mod ids, versions, dependencies, side and what each one does.</span></a>
<a class="card" href="reference.html"><b>Commands &amp; config</b><span><code>/rquests</code>, <code>/rteam</code> and every properties file.</span></a>
</div>

<h2>Modules</h2>
{table(["Gradle module", "Mod id", "Version", "Role"], [
    ["<code>:</code> (root)", "<code>reflib</code>", "API level 5", "Shared library every other mod depends on."],
    ["<code>:reflibquests</code>", "<code>reflibquests</code>", "1.2.0", "The quest book, tasks, rewards, GUI and the public quest API."],
    ["<code>:reflibteams</code>", "<code>reflibteams</code>", "1.1.0", "Optional party system that plugs in as the team provider."],
    ["<code>:reflibdebug</code>", "<code>reflibdebug</code>", "0.1.0", "Client-only developer tool for driving the game."],
])}

<h2>Packages</h2>
{table(["Package", "Contents"], [
    ["<code>com.levviata.reflibquests.api</code>", "<a href='quests-api.html'>QuestApi</a>, <a href='quests-events.html'>QuestEvents</a> — the stable surface for other mods and scripts."],
    ["<code>com.levviata.reflib.api</code>", "<a href='reflib.html#ReflibApi'>ReflibApi</a> (API level constant)."],
    ["<code>com.levviata.reflib.api.project</code>", "<a href='reflib.html#ReflibProjects'>ReflibProjects</a> — registers a mod against the API level."],
    ["<code>com.levviata.reflib.api.integration</code>", "<a href='reflib.html#Integrations'>Integrations</a> — version-gated soft integrations."],
    ["<code>com.levviata.reflib.api.team</code>", "<a href='reflib.html#Teams'>Teams</a>, <a href='reflib.html#TeamProvider'>TeamProvider</a>, <code>SoloTeamProvider</code>."],
    ["<code>com.levviata.reflib.api.net</code>", "<a href='reflib.html#ReflibChannel'>ReflibChannel</a>, <a href='reflib.html#MessageLimit'>MessageLimit</a>, <code>ReflibMessage</code>."],
    ["<code>com.levviata.reflib.api.data</code>", "<a href='reflib.html#DataNode'>DataNode</a>, <a href='reflib.html#Snbt'>Snbt</a>, <code>Json5</code>, <a href='reflib.html#DataFiles'>DataFiles</a>, <a href='reflib.html#DataUpgrader'>DataUpgrader</a>, <a href='reflib.html#NbtBridge'>NbtBridge</a>."],
    ["<code>com.levviata.reflib.api.assets</code>", "<a href='reflib.html#SuppliedAssets'>SuppliedAssets</a>."],
    ["<code>com.levviata.reflib.api.sync</code>", "<a href='reflib.html#DirtyTracker'>DirtyTracker</a>."],
])}

<h2>Quick start</h2>
<h3>Java (Forge mod)</h3>
{pre('''
@SubscribeEvent
public void onQuestDone(QuestEvents.QuestCompleted e) {
    System.out.println("Team " + e.getTeamId() + " finished " + e.getQuestId());
}

// elsewhere, on the server thread:
QuestApi.addProgress(player, "my_custom_task", 1);
''')}
<h3>GroovyScript</h3>
{pre('''
import com.levviata.reflibquests.api.QuestApi
import com.levviata.reflibquests.api.QuestEvents

// see the GroovyScript guide for how to register the listener
QuestApi.setProgress(player, "my_custom_task", 5)
''')}

<div class="note"><b>Threading &amp; sides</b>
All quest events are posted on the <b>server</b> thread, on the main <code>MinecraftForge.EVENT_BUS</code>. <code>QuestApi</code> must be called on
the server thread too. Nothing in <code>com.levviata.reflibquests.api</code> exists on the client in a useful way.</div>

<div class="warn"><b>Stability</b>
Only <code>QuestApi</code> and <code>QuestEvents</code> are meant as a public surface for the quests mod. The event payload types
<code>Definitions.Reward</code> and <code>Definitions.RewardTable</code> are internal model classes of <code>reflibquests</code>; they are
exposed through <code>RewardClaimPre</code>, <code>RewardItemGrant</code> and <code>LootCrateOpen</code>, but they are not part of a versioned API.</div>
"""
    page("index.html", "Overview", body)


# --------------------------------------------------------------------------- QuestApi
def build_quest_api():
    P = "quests-api.html"
    ms = ""
    ms += member("setProgress", "public static boolean setProgress(EntityPlayerMP player, String taskId, long value)",
                 "Sets the progress of a <b>custom</b> task for the player's team. The value is clamped between <code>0</code> and the task's "
                 "Max Progress, and the quest engine <b>never lowers</b> stored progress: a value at or below the current one changes nothing and posts no event. "
                 "Reaching Max Progress completes the task, and the usual events follow (<a href='quests-events.html#TaskProgress'>TaskProgress</a>, "
                 "then <a href='quests-events.html#QuestCompleted'>QuestCompleted</a> if it was the last task).",
                 extra="<div class='warn'><b>A <code>true</code> return is not a guarantee of change</b>It means the call was handed to the engine. The engine can still ignore it: "
                       "the value was not higher than the stored one, or the quest has <i>sequential tasks</i> enabled and this is not the next task to do.</div>",
                 params=[("player", "any online player of the team that should progress"), ("taskId", "the task's id, as shown in the editor"),
                         ("value", "the new absolute progress")],
                 returns="<code>true</code> when progress was written. <code>false</code> when <b>any</b> of these holds: there is no custom task with that id "
                         "(or <code>taskId</code> is <code>null</code>), the server is not running, progression is paused for that player "
                         "(<code>/rquests pause_progression</code>), the quest is already completed, the task is already done, or the team cannot progress that quest "
                         "right now (locked, dependencies not met, sequential tasks).",
                 kind="method", owner="QuestApi", page=P)
    ms += member("addProgress", "public static boolean addProgress(EntityPlayerMP player, String taskId, long delta)",
                 "Adds <code>delta</code> to the team's current progress and calls <code>setProgress</code>. The sum is clamped to <code>[0, maxProgress]</code>. "
                 "Because stored progress never decreases, a zero or negative <code>delta</code> has no effect.",
                 params=[("player", "any online player of the team"), ("taskId", "the custom task id"), ("delta", "amount to add; only positive values change anything")],
                 returns="same rules as <a href='#setProgress'><code>setProgress</code></a>.", kind="method", owner="QuestApi", page=P)
    ms += member("getProgress", "public static long getProgress(EntityPlayerMP player, String taskId)",
                 "Reads the team's progress on a custom task.",
                 params=[("player", "any online player of the team"), ("taskId", "the custom task id")],
                 returns="the stored progress, or <code>0</code> when there is no <b>custom</b> task with that id. A task of another type with the same id also reads as 0.",
                 kind="method", owner="QuestApi", page=P)
    INDEX.append({"n": "QuestApi", "k": "class", "p": P, "d": "Push custom task progress from mods and scripts"})
    body = f"""
<div class="pkg">com.levviata.reflibquests.api</div>
<h1>Class QuestApi {src(Q + 'api/QuestApi.java')}</h1>
<pre><code>{hl('public final class QuestApi')}</code></pre>
<p class="lead">Lets other mods and scripts push the progress of <b>custom tasks</b> at any moment.</p>
<div class="warn"><b>Server thread only</b>Call it from the server thread with a real <code>EntityPlayerMP</code>. The methods that change progress return
<code>false</code> instead of throwing when the task does not exist or cannot progress.</div>

<h2>Method summary</h2>
{table(["Modifier and type", "Method", "Description"], [
    ["<code>static boolean</code>", "<a href='#setProgress'><code>setProgress(EntityPlayerMP, String, long)</code></a>", "Sets a custom task's progress, clamped to <code>[0, maxProgress]</code>."],
    ["<code>static boolean</code>", "<a href='#addProgress'><code>addProgress(EntityPlayerMP, String, long)</code></a>", "Adds an amount to the current progress (progress never decreases)."],
    ["<code>static long</code>", "<a href='#getProgress'><code>getProgress(EntityPlayerMP, String)</code></a>", "Reads the team's progress, or 0 for an unknown task."],
])}
<h2>Method details</h2>
{ms}

<h2>Defining a custom task</h2>
<p>A custom task is a normal quest task whose type is <code>custom</code>. In the quest editor, create a task of type <b>Custom</b>, give it an
<b>ID</b> and set <b>Max Progress</b> (stored as the <code>value</code> parameter, minimum 1). The ID is what you pass as <code>taskId</code>; task ids are unique per book.</p>
{table(["Parameter", "Meaning"], [
    ["<code>id</code>", "The task id. Required and never blank."],
    ["<code>type</code>", "Must be <code>custom</code> — <code>QuestApi</code> ignores tasks of any other type."],
    ["<code>value</code>", "Max Progress, <code>max(1, value)</code>; the default is 1."],
])}

<h2>Two ways to drive a custom task</h2>
{table(["", "Push (QuestApi)", "Poll (CustomTaskCheck event)"], [
    ["Who decides when", "Your code, at any moment.", "The quest mod, every detection delay."],
    ["Good for", "Reacting to something that already fires an event (a kill, a block break, a Groovy hook).", "State you can read at any time (\"player has 3 hearts\", \"machine is on\")."],
    ["Call", "<code>QuestApi.addProgress(player, id, 1)</code>", "<code>event.setProgress(n)</code> inside a <a href='quests-events.html#CustomTaskCheck'>CustomTaskCheck</a> listener."],
])}
{pre('''
// Push: count zombie kills in a custom task called "zombie_slayer"
@SubscribeEvent
public void onKill(LivingDeathEvent e) {
    if (e.getSource().getTrueSource() instanceof EntityPlayerMP p && e.getEntity() instanceof EntityZombie) {
        QuestApi.addProgress(p, "zombie_slayer", 1);
    }
}
''')}
"""
    page(P, "QuestApi", body)


# --------------------------------------------------------------------------- Events
def ev_class(name, extends, doc, fields, ctor, getters, badges="", posted="", example=None, cancel=False, extra=""):
    P = "quests-events.html"
    INDEX.append({"n": "QuestEvents." + name, "k": "event", "p": f"{P}#{name}", "d": re.sub("<[^>]+>", "", doc)[:110]})
    rows = "".join(f"<tr><td class='sig'>{esc(t)}</td><td><code>{esc(n)}</code></td><td>{d}</td></tr>" for t, n, d in getters)
    for t, n, d in getters:
        INDEX.append({"n": f"{name}.{n}", "k": "method", "p": f"{P}#{name}", "d": re.sub("<[^>]+>", "", d)[:100]})
    anno = ("@Cancelable\n" if cancel else "")
    ex = f"<h4>Example</h4>{pre(example)}" if example else ""
    return f"""
<section id="{name}"><h2>{name}{badges}</h2>
{pre(anno + 'public static class QuestEvents.' + name + ' extends ' + extends)}
<p>{doc}</p>{posted}
<table><tr><th>Type</th><th>Accessor</th><th>Description</th></tr>{rows}</table>
<div class="member"><div class="sg">{hl(ctor)}</div><div class="bd"><p>Constructed by the quest mod. Listeners never construct it.</p></div></div>
{extra}{ex}</section>"""


def build_events():
    P = "quests-events.html"
    S = '<span class="badge b-srv">SERVER</span>'
    C = '<span class="badge b-cancel">CANCELABLE</span>'
    U = '<span class="badge b-fixed">NOT CANCELABLE</span>'
    out = ""
    out += """
<section id="base"><h2>Base <span class="badge b-fixed">ABSTRACT</span></h2>
""" + pre("public abstract static class QuestEvents.Base extends net.minecraftforge.fml.common.eventhandler.Event") + """
<p>Common parent of every quest event. It carries the <b>team</b> the event is about. Its <code>isCancelable()</code> returns <code>false</code>; the three
subclasses annotated with <code>@Cancelable</code> override that, so only they accept <code>setCanceled(true)</code>.</p>
<table><tr><th>Type</th><th>Accessor</th><th>Description</th></tr>
<tr><td class='sig'>UUID</td><td><code>getTeamId()</code></td><td>The team's id. With the default solo provider this equals the player's UUID; with Referred Teams or FTB Library it is the party/team id.</td></tr></table>
</section>"""
    INDEX.append({"n": "QuestEvents.Base", "k": "event", "p": f"{P}#base", "d": "Abstract parent of every quest event; carries getTeamId()"})
    INDEX.append({"n": "Base.getTeamId", "k": "method", "p": f"{P}#base", "d": "The team's id"})

    out += ev_class("TaskProgress", "Base", "A task's stored progress changed. Posted for every change, including the one that completes the task. "
                    "It does <b>not</b> carry a player — only the team.",
                    [], "public TaskProgress(UUID teamId, String taskId, long oldValue, long newValue)",
                    [("String", "getTaskId()", "Id of the task."), ("long", "getOldValue()", "Progress before the change."),
                     ("long", "getNewValue()", "Progress after the change.")], U + S,
                    example='''
@SubscribeEvent
public void onProgress(QuestEvents.TaskProgress e) {
    if (e.getTaskId().equals("zombie_slayer")) {
        System.out.println(e.getOldValue() + " -> " + e.getNewValue());
    }
}''')
    out += ev_class("QuestStarted", "Base", "A quest was marked started for the team: its first task progress, or being completed/forced complete without having started.",
                    [], "public QuestStarted(UUID teamId, String questId)", [("String", "getQuestId()", "Id of the quest.")], U + S)
    out += ev_class("QuestCompleted", "Base", "A quest was completed. Posted <i>before</i> auto-claim runs, so rewards flagged for auto-claim are claimed "
                    "right after all listeners have seen the event.",
                    [], "public QuestCompleted(UUID teamId, String questId)", [("String", "getQuestId()", "Id of the quest.")], U + S)
    out += ev_class("ChapterCompleted", "Base", "A chapter became complete. Only the quest that finishes the chapter reports it, not an optional quest done afterwards.",
                    [], "public ChapterCompleted(UUID teamId, String chapterId)", [("String", "getChapterId()", "Id of the chapter.")], U + S)
    out += ev_class("CustomTaskCheck", "Base",
                    "Posted on the server, on the main Forge event bus, <b>every detection delay</b> for each online player and each custom task they can progress. "
                    "A listener recognizes its own task by <code>getTaskId()</code> and reports with <code>setProgress</code>. After the event, if the value differs from the stored "
                    "one the quest mod writes it as the task's new progress.",
                    [], "public CustomTaskCheck(UUID teamId, EntityPlayerMP player, String taskId, long progress, long maxProgress)",
                    [("EntityPlayerMP", "getPlayer()", "The player being checked."), ("String", "getTaskId()", "The custom task's id."),
                     ("long", "getProgress()", "Current progress; reflects <code>setProgress</code> calls made by earlier listeners."),
                     ("long", "getMaxProgress()", "The task's Max Progress."),
                     ("void", "setProgress(long)", "Sets the progress, clamped to <code>[0, maxProgress]</code>. Stored progress only ever rises, so a value below the stored one is ignored.")], U + S,
                    extra="<div class='note'><b>How often?</b>Custom (and item) tasks follow the book's <b>Item Check Delay</b>; the other polled task kinds use "
                          "<a href='reference.html#cadence'><code>detection_cadence.properties</code></a>. The event is only posted for tasks the team can currently progress "
                          "(quest unlocked, not completed). Keep listeners cheap: they run for every player and every such task.</div>",
                    example='''
@SubscribeEvent
public void check(QuestEvents.CustomTaskCheck e) {
    if (!e.getTaskId().equals("full_health")) return;
    if (e.getPlayer().getHealth() >= 20f) {
        e.setProgress(e.getMaxProgress()); // completes the task; progress never goes back down
    }
}''')
    out += ev_class("CustomReward", "Base", "Posted on the server, on the main Forge event bus, when a player claims a <b>custom</b> reward. The quest mod itself does nothing "
                    "for such a reward beyond marking it granted — what happens is up to your listener.",
                    [], "public CustomReward(UUID teamId, EntityPlayerMP player, String rewardId)",
                    [("EntityPlayerMP", "getPlayer()", "The claiming player."), ("String", "getRewardId()", "The custom reward's id, as set in the editor.")], U + S,
                    example='''
@SubscribeEvent
public void reward(QuestEvents.CustomReward e) {
    if (e.getRewardId().equals("unlock_flight")) {
        e.getPlayer().capabilities.allowFlying = true;
        e.getPlayer().sendPlayerAbilities();
    }
}''')
    out += ev_class("RewardClaimPre", "Base", "Posted when a reward is about to be claimed <b>and it is certain it can be claimed</b> (ready, not claimed yet, and a choice reward already has its choice). "
                    "It covers the claim button, claim all, choice rewards, auto-claiming and the claim command, and is posted <b>once per claim</b>. Rewards rolled out of a loot crate "
                    "or a reward table are not claims of their own and do not post it. <b>Cancelling it refuses the claim</b> and leaves the reward unclaimed.",
                    [], "public RewardClaimPre(UUID teamId, EntityPlayerMP player, Reward reward)",
                    [("EntityPlayerMP", "getPlayer()", "The claiming player."),
                     ("Definitions.Reward", "getReward()", "The reward: <code>id()</code>, <code>type()</code>, <code>params()</code>.")], C + S, cancel=True,
                    example='''
@SubscribeEvent
public void gate(QuestEvents.RewardClaimPre e) {
    if (e.getReward().type().equals("command") && !e.getPlayer().isCreative()) {
        e.setCanceled(true); // survival players may not claim command rewards
    }
}''')
    out += ev_class("RewardItemGrant", "Base", "Posted when an item reward is about to give its item — for <b>every item given</b>, including items rolled out of a loot crate or a reward table. "
                    "The count already includes the random bonus. Listeners can change what is given with <code>setStack</code>; an empty stack gives nothing. When the item type of the stack "
                    "changes, an <code>only_one</code> reward is checked again against the new stack. Cancelling gives nothing and the claim fails, so the reward stays unclaimed.",
                    [], "public RewardItemGrant(UUID teamId, EntityPlayerMP player, Reward reward, ItemStack stack)",
                    [("EntityPlayerMP", "getPlayer()", "Receiving player."), ("Definitions.Reward", "getReward()", "The reward being granted."),
                     ("ItemStack", "getStack()", "The stack about to be given."),
                     ("void", "setStack(ItemStack)", "Replaces the stack. <code>null</code> becomes <code>ItemStack.EMPTY</code>, which gives nothing.")], C + S, cancel=True,
                    example='''
@SubscribeEvent
public void doubleGold(QuestEvents.RewardItemGrant e) {
    ItemStack s = e.getStack();
    if (s.getItem() == Items.GOLD_INGOT) {
        ItemStack bigger = s.copy();
        bigger.setCount(s.getCount() * 2);
        e.setStack(bigger);
    }
}''')
    out += ev_class("LootCrateOpen", "Base", "Posted when a player right-clicks a loot crate, <b>before</b> it is used up and before anything is rolled. Cancelling keeps the crate closed and unspent.",
                    [], "public LootCrateOpen(UUID teamId, EntityPlayerMP player, RewardTable table)",
                    [("EntityPlayerMP", "getPlayer()", "The opening player."),
                     ("Definitions.RewardTable", "getTable()", "The reward table the crate rolls on."),
                     ("String", "getCrateType()", "The loot crate type as stored on the crate item (<code>LootCrates.typeOf(table)</code>).")], C + S, cancel=True)

    body = f"""
<div class="pkg">com.levviata.reflibquests.api</div>
<h1>Class QuestEvents {src(Q + 'api/QuestEvents.java')}</h1>
<pre><code>{hl('public final class QuestEvents')}</code></pre>
<p class="lead">Forge events posted by Referred Quests. Register listeners on <code>MinecraftForge.EVENT_BUS</code>. All of them are posted on the server.</p>

<h2>Hierarchy</h2>
<div class="tree">net.minecraftforge.fml.common.eventhandler.Event
└─ QuestEvents.Base                 getTeamId()
   ├─ TaskProgress                  not cancelable
   ├─ QuestStarted                  not cancelable
   ├─ QuestCompleted                not cancelable
   ├─ ChapterCompleted              not cancelable
   ├─ CustomTaskCheck               not cancelable, mutable (setProgress)
   ├─ CustomReward                  not cancelable
   ├─ RewardClaimPre                @Cancelable
   ├─ RewardItemGrant               @Cancelable, mutable (setStack)
   └─ LootCrateOpen                 @Cancelable</div>

<h2>Summary</h2>
{table(["Event", "Fires when", "Cancelable", "Player"], [
    ["<a href='#TaskProgress'>TaskProgress</a>", "A task's stored progress changed", "no", "no (team only)"],
    ["<a href='#QuestStarted'>QuestStarted</a>", "A quest started for a team", "no", "no"],
    ["<a href='#QuestCompleted'>QuestCompleted</a>", "A quest was completed", "no", "no"],
    ["<a href='#ChapterCompleted'>ChapterCompleted</a>", "A chapter was completed", "no", "no"],
    ["<a href='#CustomTaskCheck'>CustomTaskCheck</a>", "Every detection delay, per player and custom task", "no", "yes"],
    ["<a href='#CustomReward'>CustomReward</a>", "A custom reward is claimed", "no", "yes"],
    ["<a href='#RewardClaimPre'>RewardClaimPre</a>", "A claim is about to happen", "<b>yes</b>", "yes"],
    ["<a href='#RewardItemGrant'>RewardItemGrant</a>", "An item is about to be given", "<b>yes</b>", "yes"],
    ["<a href='#LootCrateOpen'>LootCrateOpen</a>", "A loot crate is right-clicked", "<b>yes</b>", "yes"],
])}

<h2>Order of events</h2>
<p>Progress changes are collected by the quest engine and then posted in the order the engine produced them. For a hand-in that finishes the last task of a quest you can expect:</p>
<pre><code>{hl('''TaskProgress -> (QuestStarted, if first) -> QuestCompleted -> [auto-claim: RewardClaimPre -> RewardItemGrant / CustomReward] -> ChapterCompleted (if it finished the chapter)''')}</code></pre>
<div class="note"><b>Note</b>The engine returns <code>QuestCompleted</code> then <code>ChapterCompleted</code> in one list and the server posts them in that order, running auto-claim right after each <code>QuestCompleted</code>.
So auto-claim events can come <i>before</i> <code>ChapterCompleted</code>. Treat the order as an implementation detail.</div>

<h2>Registering a listener</h2>
{pre('''
public class MyMod {
    @Mod.EventHandler
    public void init(FMLInitializationEvent e) {
        MinecraftForge.EVENT_BUS.register(new QuestListener());
    }
}

public class QuestListener {
    @SubscribeEvent
    public void onQuest(QuestEvents.QuestCompleted e) { /* ... */ }
}
''')}
{out}
"""
    page(P, "QuestEvents", body)


# --------------------------------------------------------------------------- Groovy
def build_groovy():
    body = f"""
<h1>GroovyScript guide</h1>
<p class="lead">How to use the quest API and events from <a href="https://github.com/CleanroomMC/GroovyScript">GroovyScript</a> files.</p>

<div class="warn"><b>What this repository contains</b>
The repository has <b>no GroovyScript-specific code</b>: no compat class, no <code>mods.referredquests</code> bridge. The README and changelog list the
custom task API as usable from "mods and GroovyScript" because <code>QuestApi</code> and <code>QuestEvents</code> are plain public Java classes that Groovy can import
and call directly. This page documents that route. The GroovyScript calls themselves (<code>eventManager</code>, loader names) belong to GroovyScript — check
your installed GroovyScript version's documentation if a signature differs.</div>

<h2>1 · Import the classes</h2>
{pre('''
import com.levviata.reflibquests.api.QuestApi
import com.levviata.reflibquests.api.QuestEvents
import net.minecraft.entity.player.EntityPlayerMP
''')}

<h2>2 · Listen to events</h2>
<p>GroovyScript exposes the Forge bus through its event manager; a closure whose first parameter is typed with the event class is registered for that event.
Put listener registration in a script that runs on the <b>server</b> (<code>postInit</code> or <code>preInit</code>, as your pack organizes it).</p>
{pre('''
eventManager.listen { QuestEvents.QuestCompleted event ->
    log.info("Team ${event.teamId} completed ${event.questId}")
}
''')}

<h3>Cancelable events</h3>
{pre('''
// Block every claim of a command reward unless the claimer is an operator
eventManager.listen { QuestEvents.RewardClaimPre event ->
    def r = event.reward
    if (r.type() == "command" && !event.player.canUseCommand(2, "")) {
        event.setCanceled(true)
    }
}
''')}

<h3>Changing what an item reward gives</h3>
{pre('''
eventManager.listen { QuestEvents.RewardItemGrant event ->
    def stack = event.stack
    if (stack.item == item('minecraft:diamond').item) {
        def bigger = stack.copy()
        bigger.setCount(stack.count + 1)
        event.setStack(bigger)
    }
}
''')}

<h2>3 · Drive custom tasks</h2>
<h3>Push from a game event</h3>
{pre('''
eventManager.listen { net.minecraftforge.event.entity.living.LivingDeathEvent event ->
    def killer = event.source.trueSource
    if (killer instanceof EntityPlayerMP && event.entity instanceof net.minecraft.entity.monster.EntityZombie) {
        QuestApi.addProgress(killer, "zombie_slayer", 1)
    }
}
''')}
<h3>Report state when the quest mod asks</h3>
{pre('''
eventManager.listen { QuestEvents.CustomTaskCheck event ->
    if (event.taskId != "full_health") return
    if (event.player.health >= 20) event.setProgress(event.maxProgress)
}
''')}
<h3>Custom rewards</h3>
{pre('''
eventManager.listen { QuestEvents.CustomReward event ->
    switch (event.rewardId) {
        case "heal_me":
            event.player.heal(20)
            break
        case "xp_boost":
            event.player.addExperienceLevel(5)
            break
    }
}
''')}

<h2>Property-style access</h2>
<p>Groovy turns <code>getX()</code> into <code>.x</code>, so these are equivalent:</p>
{table(["Java", "Groovy"], [
    ["<code>event.getTeamId()</code>", "<code>event.teamId</code>"],
    ["<code>event.getTaskId()</code>", "<code>event.taskId</code>"],
    ["<code>event.getNewValue()</code>", "<code>event.newValue</code>"],
    ["<code>event.getMaxProgress()</code>", "<code>event.maxProgress</code>"],
    ["<code>event.getReward().type()</code>", "<code>event.reward.type()</code> — <code>Reward</code> is a Java record, its accessors are not getters"],
    ["<code>event.setCanceled(true)</code>", "<code>event.canceled = true</code> or <code>event.setCanceled(true)</code>"],
])}

<h2>Pitfalls</h2>
<ul>
<li><b>Server side only.</b> Events and <code>QuestApi</code> run on the server. A client-only script never sees them.</li>
<li><b>Task ids, not titles.</b> <code>taskId</code> is the id from the editor and must belong to a task of type <code>custom</code>.</li>
<li><b>Progress only goes up.</b> The engine keeps <code>max(stored, new)</code>. You cannot reset or lower a custom task from a script; use <code>/rquests change_progress reset</code> for that.</li>
<li><b>Return value.</b> <code>setProgress</code>/<code>addProgress</code> return <code>false</code> when the quest is locked, completed or progression is paused; <code>true</code> still allows the engine to ignore a non-increasing value or an out-of-order sequential task.</li>
<li><b>Hot path.</b> A <code>CustomTaskCheck</code> closure runs for every player and every active custom task each detection delay. Avoid allocations and world scans inside it.</li>
<li><b>Record accessors.</b> <code>Definitions.Reward</code> and <code>Task</code> are records: use <code>reward.id()</code>, <code>reward.type()</code>, <code>reward.params()</code>.</li>
<li><b>Script reload.</b> Reloading scripts may register a listener twice depending on how your pack reloads; guard with your own flag if you see duplicate progress.</li>
</ul>
"""
    page("groovy.html", "GroovyScript guide", body)
    INDEX.append({"n": "GroovyScript guide", "k": "guide", "p": "groovy.html", "d": "Using QuestApi and events from .groovy scripts"})


# --------------------------------------------------------------------------- Reflib
def cls_head(name, pkg, decl, desc, path):
    INDEX.append({"n": name, "k": "class", "p": f"reflib.html#{name}", "d": re.sub("<[^>]+>", "", desc)[:110]})
    return (f'<section id="{name}"><div class="pkg">{pkg}</div><h2>{name} {src(path)}</h2>'
            f'<pre><code>{hl(decl)}</code></pre><p>{desc}</p>')


def m(owner, anchor, sig, desc, **kw):
    INDEX.append({"n": f"{owner}.{anchor}", "k": "method", "p": f"reflib.html#{owner}", "d": re.sub("<[^>]+>", "", desc)[:100]})
    kw.pop("owner", None)
    return member(None, sig, desc, **kw)


def build_reflib():
    A = "com.levviata.reflib.api"
    b = ""
    b += cls_head("ReflibApi", A, "public final class ReflibApi",
                  "Holds the library's identity. <code>API_LEVEL</code> is bumped when the public API of Reference Library changes in a way mods must know about.", R + "api/ReflibApi.java")
    b += table(["Field", "Value", "Description"], [["<code>String MOD_ID</code>", "<code>\"reflib\"</code>", "Forge mod id."], ["<code>int API_LEVEL</code>", "<code>5</code>", "Current API level."]])
    b += "</section>"

    b += cls_head("ReflibProjects", A + ".project", "public final class ReflibProjects",
                  "Registry of the mods built on Reflib. Registration fails fast when a mod needs a newer API level than the installed library provides.", R + "api/project/ReflibProjects.java")
    b += m("ReflibProjects", "register", "public static synchronized Project register(String modId, String version, int requiredApiLevel)",
           "Registers a project. Call once, early (pre-init).",
           params=[("modId", "non-blank mod id"), ("version", "the project's version string"), ("requiredApiLevel", "minimum <code>ReflibApi.API_LEVEL</code> it needs, ≥ 1")],
           returns="the <code>Project</code> record <code>(modId, version, requiredApiLevel)</code>.",
           throws=[("IllegalArgumentException", "blank <code>modId</code>, or <code>requiredApiLevel &lt; 1</code>"),
                   ("IllegalStateException", "installed API level is lower than required (message says to update reflib), or the id is already registered")])
    b += m("ReflibProjects", "all", "public static synchronized List<Project> all()", "A copy of every registered project, in registration order.")
    b += "</section>"

    b += cls_head("Integrations", A + ".integration", "public final class Integrations",
                  "Version-gated soft integrations. A mod registers a factory for another mod and a version range; it runs only when that mod is loaded and its version fits. "
                  "A failing integration is logged and disabled, never fatal.", R + "api/integration/Integrations.java")
    b += m("Integrations", "register", "public static synchronized void register(String modId, String versionRange, Supplier<Runnable> factory)",
           "Queues an integration.", params=[("modId", "the other mod's id"), ("versionRange", "Maven range such as <code>[1.2,2)</code>; <code>null</code>, empty or <code>*</code> matches any version"),
                                            ("factory", "supplies the <code>Runnable</code> that installs the integration")])
    b += m("Integrations", "activateAll", "public static int activateAll()", "Runs every queued integration whose mod is present and in range, then clears the queue.", returns="how many were activated.")
    b += m("Integrations", "activateAll", "public static synchronized int activateAll(Function<String, String> versionLookup)", "Same, with a custom lookup (used by tests).",
           params=[("versionLookup", "maps mod id to version, or <code>null</code> when absent")], returns="how many were activated.")
    b += m("Integrations", "versionMatches", "public static boolean versionMatches(String range, String version)", "Tests a version against a Maven range.",
           throws=[("IllegalArgumentException", "the range is not a valid version spec")])
    b += "</section>"

    b += cls_head("Teams", A + ".team", "public final class Teams",
                  "Global entry point for team lookup. Defaults to <code>SoloTeamProvider</code> (every player is a one-person team whose id is the player's UUID). One mod may replace it — "
                  "Referred Teams does so with <code>PartyTeamProvider</code>.", R + "api/team/Teams.java")
    b += m("Teams", "get", "public static synchronized TeamProvider get()", "The active provider.")
    b += m("Teams", "install", "public static synchronized void install(TeamProvider replacement)", "Replaces the provider. Only one replacement is allowed.",
           throws=[("IllegalStateException", "a provider was already installed"), ("NullPointerException", "<code>replacement</code> is null")])
    b += m("Teams", "addListener", "public static void addListener(Teams.ChangeListener listener)", "Subscribes to team membership changes. <code>ChangeListener</code> is a functional interface: <code>void teamChanged(UUID player)</code>.")
    b += m("Teams", "removeListener", "public static void removeListener(Teams.ChangeListener listener)", "Unsubscribes.")
    b += m("Teams", "notifyChanged", "public static void notifyChanged(UUID player)", "Providers call this when a player's team changed. A listener that throws a <code>RuntimeException</code> is logged and the others still run.")
    b += "</section>"

    b += cls_head("TeamProvider", A + ".team", "public interface TeamProvider", "Strategy for resolving teams.", R + "api/team/TeamProvider.java")
    b += m("TeamProvider", "teamOf", "UUID teamOf(UUID player)", "The id of the player's team.")
    b += m("TeamProvider", "membersOf", "Set<UUID> membersOf(UUID team)", "Every player UUID in the team (including offline players the provider still knows).")
    b += "</section>"

    b += cls_head("ReflibChannel", A + ".net", "public final class ReflibChannel",
                  "A network channel with fragmentation, reassembly and server-side rate limiting built in. Messages implement <code>ReflibMessage</code> "
                  "(<code>write(PacketBuffer)</code> / <code>read(PacketBuffer)</code>) and need a public no-argument constructor. Limits live in "
                  "<a href='reference.html#net'><code>config/reflib_net.properties</code></a>.", R + "api/net/ReflibChannel.java")
    b += m("ReflibChannel", "create", "public static ReflibChannel create(String modId)", "Creates a channel with protocol version <code>\"1\"</code>.",
           throws=[("IllegalArgumentException", "name empty or longer than 20 characters"), ("IllegalStateException", "a channel with that name already exists")])
    b += m("ReflibChannel", "create", "public static ReflibChannel create(String modId, String protocolVersion)", "Same with an explicit protocol version.")
    b += m("ReflibChannel", "register", "public <M extends ReflibMessage> ReflibChannel register(Class<M> type, Side receiver, Handler<M> handler)",
           "Registers a message type; returns the channel for chaining. <code>Handler&lt;M&gt;</code> is <code>void handle(M message, Context context)</code> and <code>Context</code> is <code>record Context(Side side, EntityPlayerMP sender)</code>.")
    b += m("ReflibChannel", "register", "public <M extends ReflibMessage> ReflibChannel register(Class<M> type, Side receiver, Handler<M> handler, MessageLimit limit)",
           "As above with an explicit <a href='#MessageLimit'>MessageLimit</a>.")
    b += m("ReflibChannel", "sendToServer", "public void sendToServer(ReflibMessage message)", "Client → server.")
    b += m("ReflibChannel", "sendTo", "public void sendTo(ReflibMessage message, EntityPlayerMP player)", "Server → one client.")
    b += m("ReflibChannel", "sendToAll", "public void sendToAll(ReflibMessage message)", "Server → every client.")
    b += "<div class='note'><b>Only client→server is limited</b>What the server sends to clients never goes through the limiter.</div></section>"

    b += cls_head("MessageLimit", A + ".net", "public record MessageLimit(boolean expensive, int maxBytes, int burst, double perSecond)",
                  "How much a message type may cost the receiver. It only matters for messages a client sends to the server.", R + "api/net/MessageLimit.java")
    b += table(["Component", "Meaning"], [
        ["<code>expensive</code>", "Paid for from a smaller budget; for handlers that walk a whole book, serialize a lot or write files."],
        ["<code>maxBytes</code>", "Largest allowed size once reassembled; a message announcing more is dropped on its first fragment."],
        ["<code>burst</code>, <code>perSecond</code>", "A bucket of this type's own on top of the shared one. A <code>burst</code> of 0 means none; otherwise <code>perSecond</code> must be &gt; 0."]])
    b += m("MessageLimit", "ordinary", "public static MessageLimit ordinary()", "No byte limit, not expensive, no own bucket.")
    b += m("MessageLimit", "costly", "public static MessageLimit costly()", "Like <code>ordinary()</code> but <code>expensive</code>.")
    b += m("MessageLimit", "maxBytes", "public MessageLimit maxBytes(int bytes)", "Copy with a size cap. Constant <code>NO_BYTE_LIMIT = Integer.MAX_VALUE</code>.")
    b += m("MessageLimit", "rate", "public MessageLimit rate(int burst, double perSecond)", "Copy with its own bucket.",
           throws=[("IllegalArgumentException", "<code>maxBytes &lt; 1</code>, a negative rate/burst, or a burst without a positive rate")])
    b += pre('''
ReflibChannel CH = ReflibChannel.create("mymod")
    .register(OpenBookMsg.class, Side.SERVER, (msg, ctx) -> handle(ctx.sender(), msg),
              MessageLimit.costly().maxBytes(64 * 1024).rate(4, 0.5));
CH.sendToServer(new OpenBookMsg());''')
    b += "</section>"

    b += cls_head("DataNode", A + ".data", "public sealed interface DataNode",
                  "Immutable, loader-independent data tree used for every book file. Variants: <code>Str</code>, <code>Int</code>, <code>Lng</code>, <code>Dbl</code>, <code>Bool</code>, "
                  "<code>Lst(List&lt;DataNode&gt;)</code> and <code>Compound(Map&lt;String, DataNode&gt;)</code>. Lists and maps are copied into unmodifiable collections.", R + "api/data/DataNode.java")
    b += table(["<code>Compound</code> method", "Description"], [
        ["<code>static Compound empty()</code>", "A compound with no entries."],
        ["<code>Compound with(String key, …)</code>", "Returns a copy with the key set. Overloads for <code>DataNode</code>, <code>String</code>, <code>int</code>, <code>long</code>, <code>double</code>, <code>boolean</code>."],
        ["<code>Compound without(String key)</code>", "Returns a copy without the key."],
        ["<code>boolean has(String key)</code>, <code>DataNode get(String key)</code>", "Presence test / raw lookup."],
        ["<code>String getString(key, fallback)</code>", "Typed reads with a fallback: <code>getInt</code>, <code>getLong</code>, <code>getDouble</code>, <code>getBool</code> likewise."],
        ["<code>List&lt;DataNode&gt; getList(key)</code>, <code>Compound getCompound(key)</code>", "Nested access."]])
    b += "</section>"

    b += cls_head("Snbt", A + ".data", "public final class Snbt", "Parser and printer for stringified NBT, the format of quest files.", R + "api/data/Snbt.java")
    b += m("Snbt", "parse", "public static DataNode.Compound parse(String text)", "Strict parse.", throws=[("SnbtException", "malformed text; <code>getLine()</code> and <code>getColumn()</code> locate it")])
    b += m("Snbt", "parseLenient", "public static DataNode.Compound parseLenient(String text)", "Lenient parse for hand-edited files.")
    b += m("Snbt", "print", "public static String print(DataNode node)", "Pretty-printed.")
    b += m("Snbt", "printCompact", "public static String printCompact(DataNode node)", "Single-line form.")
    b += "<p>Companion: <code>Json5.print(DataNode)</code> prints the same tree as JSON5.</p></section>"

    b += cls_head("DataFiles", A + ".data", "public final class DataFiles", "Reads and writes data files safely. Unreadable files are moved aside, never overwritten.", R + "api/data/DataFiles.java")
    b += m("DataFiles", "write", "public static void write(Path file, DataNode.Compound data) throws IOException", "Writes SNBT.")
    b += m("DataFiles", "writeJson5", "public static void writeJson5(Path file, DataNode.Compound data) throws IOException", "Writes JSON5.")
    b += m("DataFiles", "read", "public static DataNode.Compound read(Path file) throws IOException", "Strict read; throws <code>DataFiles.DataFileException</code> (an <code>IOException</code> that names the file).")
    b += m("DataFiles", "readLenient", "public static DataNode.Compound readLenient(Path file) throws IOException", "Lenient read.")
    b += m("DataFiles", "setAside", "public static Path setAside(Path file) throws IOException", "Renames an unreadable file out of the way and returns the new path. An earlier file set aside is never replaced: the name gets a number.")
    b += "</section>"

    b += cls_head("DataUpgrader", A + ".data", "public final class DataUpgrader", "Versioned migrations. Data carries a <code>dataVersion</code> key; each step upgrades from one version to the next.", R + "api/data/DataUpgrader.java")
    b += m("DataUpgrader", "constructor", "public DataUpgrader(int currentVersion)", "", throws=[("IllegalArgumentException", "<code>currentVersion &lt; 0</code>")])
    b += m("DataUpgrader", "step", "public DataUpgrader step(int fromVersion, UnaryOperator<DataNode.Compound> upgrade)", "Registers the step that upgrades <code>fromVersion</code> to <code>fromVersion+1</code>.",
           throws=[("IllegalArgumentException", "<code>fromVersion</code> outside <code>[0, currentVersion-1]</code>"), ("IllegalStateException", "step already registered")])
    b += m("DataUpgrader", "upgrade", "public DataNode.Compound upgrade(DataNode.Compound data)", "Applies the steps in order.",
           throws=[("IllegalStateException", "data is <b>newer</b> than <code>currentVersion</code> — refused so nothing is lost")])
    b += "</section>"

    b += cls_head("NbtBridge", A + ".data", "public final class NbtBridge", "Converts between <code>DataNode.Compound</code> and Minecraft's <code>NBTTagCompound</code>.", R + "api/data/NbtBridge.java")
    b += m("NbtBridge", "toNbt", "public static NBTTagCompound toNbt(DataNode.Compound compound)", "")
    b += m("NbtBridge", "fromNbt", "public static DataNode.Compound fromNbt(NBTTagCompound tag)", "")
    b += "</section>"

    b += cls_head("SuppliedAssets", A + ".assets", "public final class SuppliedAssets",
                  "Assets of other mods that are not shipped but fetched at launch by AssetMover from a declared CurseForge file. Nothing outside declared paths is exposed, and never the <code>minecraft</code> domain.",
                  R + "api/assets/SuppliedAssets.java")
    b += m("SuppliedAssets", "declareCurseForge", "public static Requirement declareCurseForge(String projectId, String displayName, String curseProject, String curseFile, List<String> paths)",
           "Declares a <b>required</b> supplied asset set.", params=[("projectId", "your mod id"), ("curseProject / curseFile", "CurseForge project and file ids"), ("paths", "<code>assets/&lt;domain&gt;/&lt;path&gt;</code>, as inside the jar")])
    b += m("SuppliedAssets", "declareCurseForgeOptional", "public static Requirement declareCurseForgeOptional(String projectId, String displayName, String curseProject, String curseFile, List<String> paths)", "Same, optional.")
    b += m("SuppliedAssets", "has", "public static boolean has(String domain, String path)", "Whether a declared file exists.")
    b += m("SuppliedAssets", "read", "public static byte[] read(String domain, String path)", "Its bytes.")
    b += m("SuppliedAssets", "missing", "public static List<Requirement> missing()", "Required sets not present. <code>missingOptional()</code> lists the optional ones.")
    b += m("SuppliedAssets", "alias", "public static void alias(String domain, String path, String originalPath)", "Serves <code>originalPath</code> under another name; <code>resolveAlias(domain, path)</code> reverses it.")
    b += "<p>Also: <code>isPresent(projectId)</code>, <code>requirements()</code>, <code>keys()</code>, <code>domains()</code>, <code>refresh(Path)</code> (called by the client bridge).</p></section>"

    b += cls_head("DirtyTracker", A + ".sync", "public final class DirtyTracker<R, K>", "Thread-safe per-recipient set of changed keys, used to send only what changed.", R + "api/sync/DirtyTracker.java")
    b += m("DirtyTracker", "mark", "public synchronized void mark(R recipient, K key)", "Marks one key dirty (de-duplicated, insertion ordered).")
    b += m("DirtyTracker", "markForAll", "public synchronized void markForAll(Collection<? extends R> recipients, K key)", "Marks for many.")
    b += m("DirtyTracker", "hasDirty", "public synchronized boolean hasDirty(R recipient)", "")
    b += m("DirtyTracker", "drain", "public synchronized List<K> drain(R recipient)", "Returns and clears the recipient's dirty keys.")
    b += m("DirtyTracker", "remove", "public synchronized void remove(R recipient)", "Forgets a recipient (log-out).")
    b += "</section>"

    body = f"""<h1>Reference Library <small style="font-weight:400;color:var(--muted)">reflib</small></h1>
<p class="lead">The shared library under every Referred mod. API level <code>5</code>. Packages under <code>com.levviata.reflib.api</code>.</p>
<div class="warn"><b>Server owns the rules</b>Every client→server message is rate limited and size capped before it is decoded; see <a href="reference.html#net">reflib_net.properties</a>.</div>
{b}"""
    page("reflib.html", "Reflib library", body)


# --------------------------------------------------------------------------- Mods
def build_mods():
    body = f"""
<h1>The four mods</h1>
<p class="lead">All four target Minecraft 1.12.2 on Cleanroom (Forge API).</p>

<h2 id="reflib">Reference Library <code>reflib</code></h2>
<p>Root Gradle module. Provides the <a href="reflib.html">library API</a>: channel, data tree, SNBT, teams, integration registry, supplied assets, request limits. Needed by the others
(<code>required-after:reflib</code>).</p>

<h2 id="reflibquests">Referred Quests <code>reflibquests</code> <small>1.2.0</small></h2>
<p>The quest book. Declared with <code>dependencies = "required-after:reflib"</code>. Highlights:</p>
<ul>
<li>Task types: item (Item List, NBT Mode, Ignore Damage/Metadata), fluid, Forge Energy, XP, checkmark, advancement, kill, location, dimension, biome, structure (vanilla + HBM NTM:CE), observation, interaction, stat, stage, <b>custom</b>.</li>
<li>Rewards: item, choice, random, loot, all-table, command, XP, XP levels, stage, <b>custom</b>, and more.</li>
<li>Task Screens (1×1 … 7×7), loot crates, in-game editor with undo/redo, theming, FTB Quests / BetterQuesting import &amp; export.</li>
<li>Public API: <a href="quests-api.html">QuestApi</a> and <a href="quests-events.html">QuestEvents</a>. Optional Game Stages support; compatible with FTB Library teams.</li>
<li>Command <code>/rquests</code> (alias <code>/rq</code>) — see <a href="reference.html#rquests">commands</a>.</li>
</ul>

<h2 id="reflibteams">Referred Teams <code>reflibteams</code> <small>1.1.0</small></h2>
<p><code>required-after:reflib</code>, <code>acceptableRemoteVersions = "*"</code>. Installs <code>PartyTeamProvider</code> through <code>Teams.install(...)</code>, so quests, progress and rewards are shared by a party.
Command <code>/rteam</code> (alias <code>/party</code>); config <code>maxMembers</code> (2–64, default 8). Use FTB Library instead if you already run it — Referred Quests supports both.</p>

<h2 id="reflibdebug">Reflib Debug Control <code>reflibdebug</code> <small>0.1.0</small></h2>
<p><b>Client-only</b> (<code>clientSideOnly = true</code>, <code>acceptableRemoteVersions = "*"</code>). A developer tool. On start it opens a token-protected control port on
<code>127.0.0.1</code> (first free port in 47100–47199) and writes the port and a random token to <code>reflibdebug.port</code> in the game directory. A script sends one line
<code>&lt;token&gt; &lt;verb&gt; …</code> per connection; verbs include <code>ping</code>, <code>status</code>, <code>shot</code> (screenshot), <code>move</code>/<code>click</code>/<code>wheel</code> (mouse),
<code>key</code>/<code>type</code>/<code>press</code> (keyboard), <code>chat</code>, <code>worlds</code>/<code>openworld</code>, <code>resize</code> and <code>gui</code>. It only listens on loopback, but it is not meant for player installs.</p>

<table><tr><th>Mod</th><th>Id</th><th>Side</th><th>Depends on</th></tr>
<tr><td>Reference Library</td><td><code>reflib</code></td><td>both</td><td>—</td></tr>
<tr><td>Referred Quests</td><td><code>reflibquests</code></td><td>both</td><td><code>required-after:reflib</code></td></tr>
<tr><td>Referred Teams</td><td><code>reflibteams</code></td><td>server logic, any client</td><td><code>required-after:reflib</code></td></tr>
<tr><td>Reflib Debug Control</td><td><code>reflibdebug</code></td><td>client only</td><td>—</td></tr></table>
"""
    page("mods.html", "The four mods", body)
    INDEX.append({"n": "Mods overview", "k": "guide", "p": "mods.html", "d": "reflib, reflibquests, reflibteams, reflibdebug"})


# --------------------------------------------------------------------------- Reference
def build_reference():
    body = f"""
<h1>Commands &amp; config files</h1>

<h2 id="rquests">/rquests <small style="font-weight:400">alias /rq</small></h2>
<p>Permission level 0 for the player commands; the admin commands check permission/edit mode inside. Editing commands also require <b>edit mode</b> on the server.</p>
<h3>Player</h3>
{table(["Subcommand", "Purpose"], [
    ["<code>list</code>", "List quests the player can see."], ["<code>info &lt;quest&gt;</code>", "Show one quest."],
    ["<code>check &lt;task&gt;</code> / <code>submit &lt;task&gt;</code>", "Re-check / hand in items for a task."],
    ["<code>claim &lt;reward&gt; [choice]</code>", "Claim a reward (fires <a href='quests-events.html#RewardClaimPre'>RewardClaimPre</a>)."],
    ["<code>claimall</code>", "Claim everything claimable."], ["<code>open_book [player] [quest]</code>", "Open the book."]])}
<h3>Admin</h3>
{table(["Subcommand", "Purpose"], [
    ["<code>complete | reset &lt;quest|all&gt; [player]</code>", "Force a quest's state."],
    ["<code>reload</code>", "Reload the book from disk."], ["<code>lock | blockrewards &lt;true|false&gt; [player]</code>", "Lock the book or block reward claims."],
    ["<code>problems</code>", "List book problems."], ["<code>export</code>", "Export the book."],
    ["<code>bq_export</code> / <code>bq_import</code>", "BetterQuesting conversion."],
    ["<code>delete_empty_reward_tables</code>", "Clean up unused tables."],
    ["<code>generate_chapter from_entire_creative_list | from_player_inventory | from_inventory [x y z]</code>", "Generate a chapter of item tasks."],
    ["<code>export_reward_table_to_chest &lt;table&gt; [x y z]</code> / <code>import_reward_table_from_chest &lt;name&gt; [x y z]</code>", "Move a reward table to or from a chest."],
    ["<code>editing_mode | pause_progression [true|false] [player]</code>", "Toggle edit mode / pause progress (<code>QuestApi</code> returns false while paused)."],
    ["<code>change_progress &lt;reset|reset_deps|complete|complete_deps&gt; [player|*] [id]</code>", "Bulk progress changes."],
    ["<code>clear_item_display_cache</code>", "Drop cached item displays."],
    ["<code>held_rewards &lt;list|give|discard&gt; [player]</code>", "Manage rewards held back for a player."]])}
<p>The older name <code>generate_chapter_with_all_items_in_game</code> still works and is not listed in tab completion.</p>

<h2 id="rteam">/rteam <small style="font-weight:400">alias /party</small></h2>
{pre('/rteam <create <name> | invite <player> | join <party> | leave | kick <player> | disband | info | list | invites>')}

<h2 id="net">config/reflib_net.properties</h2>
<p>Written with defaults on first start. Only what clients send <i>to the server</i> is limited. Bad values keep their default.</p>
{table(["Key", "Default", "Meaning"], [
    ["<code>frame_burst</code> / <code>frames_per_second</code>", "120 / 100", "Frames per player (every fragment is a frame)."],
    ["<code>byte_burst</code> / <code>bytes_per_second</code>", "1 MiB / 256 KiB", "Frame bytes per player, counted before decoding."],
    ["<code>ordinary_burst</code> / <code>ordinary_per_second</code>", "40 / 20", "Whole ordinary messages."],
    ["<code>expensive_burst</code> / <code>expensive_per_second</code>", "6 / 1", "Messages registered as expensive."],
    ["<code>max_queued_per_player</code> / <code>max_queued_total</code>", "64 / 2048", "Accepted but not yet run on the server thread."],
    ["<code>max_pending_transfers</code>", "256", "Unfinished fragmented messages, all senders."],
    ["<code>max_pending_bytes_per_sender_kib</code> / <code>…_total_kib</code>", "16384 / 65536", "Memory unfinished fragments may hold."],
    ["<code>disconnect_after_refused</code> / <code>violation_window_seconds</code>", "2000 / 10", "Refused frames per window before disconnect (0 = never)."],
    ["<code>warn_interval_seconds</code>", "30", "At most one log line per kind per interval."]])}
<p>Fixed: 4 pending transfers per sender, 30 s transfer timeout, 8 MiB per message, 28 000 bytes per fragment.</p>

<h2 id="cadence">config/reflibquests/detection_cadence.properties</h2>
<p>Ticks between polls for task kinds that have no event to hook. Written with defaults when missing; re-read when the book loads or reloads. Maximum 1200 ticks. Item and custom tasks
follow the book's <b>Item Check Delay</b> instead.</p>
{table(["Task type", "Default (ticks)"], [["<code>location</code>", "3"], ["<code>stat</code>", "3"], ["<code>advancement</code>", "5"], ["<code>biome</code>", "20"],
                                         ["<code>structure</code>", "20"], ["<code>gamestage</code>", "20"], ["<code>dimension</code>", "100"]])}

<h2 id="limits">config/reflibquests/limits.properties</h2>
<p>Per-operation limits for the quest mod. See <a href="{BLOB}docs/security-and-reliability.md">docs/security-and-reliability.md</a> for the full table.</p>

<h2 id="teams">Referred Teams config</h2>
{table(["Option", "Range", "Default", "Meaning"], [["<code>maxMembers</code>", "2 – 64", "8", "Largest party, owner included."]])}
"""
    page("reference.html", "Commands & config", body)
    INDEX.append({"n": "/rquests", "k": "command", "p": "reference.html#rquests", "d": "Quest command and subcommands"})
    INDEX.append({"n": "/rteam", "k": "command", "p": "reference.html#rteam", "d": "Party command"})
    INDEX.append({"n": "detection_cadence.properties", "k": "config", "p": "reference.html#cadence", "d": "Polling interval per task type"})
    INDEX.append({"n": "reflib_net.properties", "k": "config", "p": "reference.html#net", "d": "Network rate limits"})


SEARCH_JS = r"""
(function(){
  var q=document.getElementById('q'),h=document.getElementById('hits');
  function run(){
    var t=q.value.trim().toLowerCase();
    if(!t){h.style.display='none';return}
    var r=(window.SEARCH_INDEX||[]).map(function(e){
      var n=e.n.toLowerCase(),s=0;
      if(n===t)s=100;else if(n.indexOf(t)===0)s=60;else if(n.indexOf(t)>=0)s=40;else if((e.d||'').toLowerCase().indexOf(t)>=0)s=10;
      return [s,e]}).filter(function(x){return x[0]>0}).sort(function(a,b){return b[0]-a[0]}).slice(0,25);
    h.innerHTML=r.length?r.map(function(x){var e=x[1];return '<a href="'+e.p+'">'+e.n.replace(/</g,'&lt;')+' <em style="opacity:.6">· '+e.k+'</em><span>'+(e.d||'').replace(/</g,'&lt;')+'</span></a>'}).join(''):'<a>No results</a>';
    h.style.display='block'}
  var tb=document.getElementById('theme');
  function paint(){var t=document.documentElement.dataset.theme;tb.textContent='Theme: '+(t==='flat'?'One Color':'Minecraft')}
  tb.addEventListener('click',function(){var n=document.documentElement.dataset.theme==='flat'?'mc':'flat';document.documentElement.dataset.theme=n;try{localStorage.setItem('rq-theme',n)}catch(e){}paint()});
  paint();
  q.addEventListener('input',run);
  q.addEventListener('focus',run);
  document.addEventListener('click',function(e){if(e.target!==q&&!h.contains(e.target))h.style.display='none'});
  document.addEventListener('keydown',function(e){if(e.key==='/'&&document.activeElement!==q){e.preventDefault();q.focus()}if(e.key==='Escape'){h.style.display='none';q.blur()}});
})();
"""

if __name__ == "__main__":
    os.makedirs(OUT + "/assets", exist_ok=True)
    build_quest_api(); build_events(); build_groovy(); build_reflib(); build_mods(); build_reference(); build_index()
    # de-duplicate index
    seen, idx = set(), []
    for e in INDEX:
        key = (e["n"], e["p"])
        if key not in seen:
            seen.add(key); idx.append(e)
    with open(OUT + "/assets/search-index.js", "w", encoding="utf-8") as f:
        f.write("window.SEARCH_INDEX=" + json.dumps(idx, ensure_ascii=False) + ";")
    with open(OUT + "/assets/search.js", "w", encoding="utf-8") as f:
        f.write(SEARCH_JS)
    open(OUT + "/.nojekyll", "w").close()
    print("pages:", len(os.listdir(OUT)), "index entries:", len(idx))
