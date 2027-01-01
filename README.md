# Traveler

A companion-focused Minecraft mod for NeoForge. Recruit your own Travelers, choose their permanent professions, equip them, assign them to work, and bring them with you across the Overworld and the Nether. They fight beside you, farm for you, keep watch at night, and wait for you to call them back with a Totem of Undying if they fall.

## What the mod adds

Recruit companions
- A new Traveler waits in every newly generated village.
- Trade the required items with them to earn their trust and recruit them. Each gold ingot can be offered one at a time, and the companion reacts with different lines as recruitment progresses.
- Every Traveler has an individual name, appearance, and personality, and belongs to you once recruited.

Choose a permanent profession
- Each companion can pick one permanent profession that cannot be changed later.
- The profession determines their growth path and combat style.

Fight together
- Companions follow you, take hits for you, automatically target enemies, and counterattack when you are attacked.
- They block with shields, pursue targets, disengage, and catch up safely when you retreat, even across dimensions.

Put them to work
- Assign life profession companions to a work area and they will farm, fish, chop trees, ranch, cook, repair gear, smelt materials, or run an alchemy workshop automatically.
- Finished goods are delivered to the storage container you choose.
- Broken tools are replaced from spare supplies, and companions pause safely when their inventory is full.

Settle down
- Use the Command Scepter to bind beds, chairs, and mounts.
- At night companions return to their beds; during the day they can rest in chairs you place.
- Bind a horse, camel, donkey, or mule and companions will ride it to follow you.

## Professions

### Combat professions

- Warrior: A balanced front-line fighter who holds the line with equal measures of offense and defense.
- Ranger: A steady ranged specialist who controls the battlefield from a distance.
- Berserker: A fearless dual-wielding attacker who trades caution for relentless pressure and sustains through the fight.
- Necromancer: A lone commander who turns a growing undead host into an army of one.
- Frost Mage: A ranged control and shatter-burst mage who slows and freezes enemies with frost, then shatters them for burst damage.

Combat professions grow from level 1 to level 16 and become stronger along their chosen combat style. They fight automatically alongside you.

### Life professions

- Farmer: Harvests and replants crops.
- Fisher: Fishes automatically.
- Lumberjack: Fells whole trusted trees and replants saplings.
- Rancher: Breeds and culls livestock, shears sheep, and collects eggs.
- Chef: Cooks with furnaces and smokers, and supplies meals to hungry companions. The cooking list can be searched by name, item ID, or Chinese pinyin. With Farmer's Delight installed, chefs also use cooking pots and cutting boards.
- Blacksmith: Repairs damaged equipment at anvils and smelts materials in registered furnaces and blast furnaces. The blacksmith hammer is a pickaxe-type weapon that can mine and attack.
- Alchemist: Grows nether wart, brews potions automatically for player requests, and throws buff potions to the player in combat.

Life profession companions only defend themselves. They do not join active combat and cannot be reassigned to another profession.

## Work areas

Work areas are the core of the life gameplay. After assigning a companion to an area, you choose:

- Work area chunks: the chunks the companion may work and move in.
- Storage container: products are delivered here.
- Workplace point, farm, ranch, or kitchen: the specific work location.

Companions do not force-load chunks. A work area only uses chunks you selected that are naturally loaded and currently simulating entities. If a chest is broken, chunks are unloaded, or a path is blocked, the companion pauses safely and keeps its items. Items are never created or destroyed. Unreachable targets are temporarily deferred so the companion can try other work first.

## Command Scepter

A multi-purpose tool. Use Shift plus the mouse wheel to switch between two modes:

- Bind mode: right-click a companion first, then right-click a bed, chair, or mount to bind it. Left-click to unbind.
- Recall mode: sneak and right-click air to recall all following companions, or sneak and right-click a block to release them.

Sneak and left-click air to toggle all nearby companions between Follow and Leisure.

## Other features

- Companion archive: view the location, status, and equipment of all recruited companions.
- Companion biography: open it from the character screen to see days served, kill counts, and records of recruitment, first travels to other dimensions, first defeats, deaths, and revivals.
- Companion renaming: use the Name button next to the name on the character screen. Names can be up to 32 English letters or 16 Chinese characters.
- Revival: after a companion falls, consume a Totem of Undying to bring them back.
- Cosmetic armor: dress companions in appearance gear without changing their stats.
- Furniture: craftable tables and chairs so companions can sit and rest.
- Mounts: bind horses, camels, donkeys, or mules and companions will ride and follow you. Only ranged/magic professions (Ranger, Necromancer, Frost Mage) fight while mounted; melee professions dismount for combat.
- Auto eating: injured companions eat from their supplies to heal.
- Work safety: companions handle tool replacements, storage overflow, blocked paths, and chunk unloading without losing items.

## Installation

1. Install Minecraft 1.21.1.
2. Install NeoForge 21.1.0 or newer for Minecraft 1.21.1.
3. Put the mod jar into your mods folder.
4. Java 21 is required.

Single-player and dedicated servers are both supported. The downloaded file is named traveler-1.21.1-1.4.0.jar.

## Optional compatibility

These mods are not required. Install them for extra features; the mod works normally without them:

- Curios: adds accessory slots for companions.
- Waystones: companions follow you when you teleport with Waystones.
- Farmer's Delight: adds compatible food, crops, storage containers, a cooking pot, and a cutting board for companions.
- Jade: shows a companion's profession, mana, experience, and current state when targeted.

## FAQ

Will companions spawn on their own?
No. A Traveler appears in each newly generated village and waits to be recruited. Villages you have already explored do not receive a companion later, so finding new companions requires exploring unreached areas for new villages.

Do companions drop equipment when they die?
Yes, once and only once. Remember to pick it up.

Can companions change professions?
No. A profession is permanent once chosen, so choose carefully.

Can this be used on a server?
Yes. All checks run on the server side, so it is safe for multiplayer servers.

## Future plans

- Add more playable professions for companions in future updates.
- Expand mod integrations so companions work with more modded food, farming, storage, and adventure systems.
- Keep improving companion AI and everyday quality-of-life interactions.

Traveler 1.4.0 - Minecraft 1.21.1 - NeoForge
