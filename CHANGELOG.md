# Changelog

[+] added / [=] fixed or changed / [-] removed

## init
- [+] add initial Fabric mod project (Gradle build, mod entrypoint, mixin config, license)

## 1-1
- [+] add client-only NPC data, NPC manager and per-world JSON storage
- [+] add temporary commands to create and edit NPCs
- [+] add NPCs that face the player

## 1-2
- [+] add the edit screen (`/cinema gui`)
- [+] add NPC poses
- [+] add live updating of NPCs while editing

## 1-3-a
- [=] rework the edit screen into a modern UI with left (list / add mob) and right (edit NPC) panels
- [+] add a button to hide the whole UI

## 1-4
- [+] add a mob catalog (including modded mobs) for choosing what to spawn
- [+] add custom button, list and slider widgets and a shared theme

## 1-5
- [=] rework the edit screen into a compact layout that scales with the GUI scale and font size

## add todo
- [+] add a TODO list

## 2-2
- [+] add a card grid with mob icons to the "add mob" tab
- [+] add player NPC creation from the tab row
- [+] add a developer tuner for mob icons

## 2-3
- [+] add roll and height adjustment for mob icons
- [=] tune mob icon angles and positions

## 2-4
- [+] add per-entity tweaks for entities that were invisible or moved after spawning (e.g. evoker fangs)
- [+] add a dev mode toggled from the search box

## 3-1
- [+] add player NPCs with any username's skin and a slim / wide model choice
- [+] add player history
- [+] add scene freeze
- [+] add a text field widget

## 3-2
- [=] fix NPCs still animating while frozen (freeze only the NPCs, not other entities)

## 4-1
- [+] add the entity profile system for per-mob settings
- [+] add profiles for chicken, evoker fangs, guardian, parrot and squid
- [+] add an animation time slider and wing flap animation

## 4-2
- [+] add creeper and shulker profiles
- [=] change animation time to 0.1 steps with interpolation

## 4-3
- [+] add per-mob integer options shown as sliders
- [+] add a slime / magma cube jump animation
- [+] add NPC styles

## 4-4
- [+] add the ender dragon with wing animation and correctly placed hitbox parts

## 4-5
- [+] add walk phase, walk strength and arm swing controls for living entities

## 4-6
- [=] refactor the motion code and make reflective field access safer with diagnostics

## 4-7
- [=] change walk control to a single -100% to 100% slider
- [=] fix arm swing not being rendered

## 5-1
- [+] add attack pose and named options for mob settings
- [+] add profiles for axolotl, bat, dolphin, evoker, fish, frog, hoglin, iron golem, panda, phantom, pufferfish, sheep, sniffer, snow golem, turtle and water mobs
- [+] add a command to dump mob fields and methods

## 5-2
- [+] add arm poses with swing progress
- [+] add keyframe-based walk support

## 5-3
- [=] tune mob icons

## 5-4
- [+] add the end crystal
- [+] add per-mob body poses
- [=] hide walk and arm controls for mobs that do not use them

## 5-5
- [+] add dropdown options
- [+] add profiles for armadillo, bee, boat, camel, cat, copper golem, cushion, fox, ghast, mooshroom, polar bear, strider, warden and wolf
- [=] disable collision and pushing for boats and player NPCs

## 5-6
- [+] add checkbox options
- [+] add automatic animation profiles and neutral mob settings

## 5-7
- [+] add animal equipment slots (body armor, carpet, harness, saddle)
- [+] add fox poses, head tilt and colors
- [+] add playback speed for long animations
- [=] change keyframe walk so 100% equals one full cycle

## 6-1
- [+] add profiles for horse, llama, wither and wither skull
- [=] improve walk values and long one-shot animations (creaking, warden, camel)

## 6-2
- [+] add the equipment menu and inventory picker with slot rules
- [+] add item use motions (bow, trident, shield, eating) and a loaded crossbow option
- [+] add number input fields

## 6-3
- [+] add Cinema creative and inventory screens for equipping NPCs
- [+] add spear attack styles and food eating defaults

## 6-4
- [=] split the right panel into Position, Motion and Equipment tabs
- [=] fix dragging items onto slots outside the inventory frame

## 6-5
- [+] add shared mob flags: on fire, glowing, baby and damage tint
- [+] add the breeze
- [=] split the edit screen into separate left, right and tuner panels

## 6-6
- [+] add an outline for the selected NPC
- [+] add UI sounds
- [=] improve X/Y/Z number fields with mouse wheel and keyboard shortcuts

## 6-7
- [=] adjust option definitions across mob profiles

## 6-8
- [+] add NPC size option
- [+] add a delete confirmation dialog and a right-click context menu
- [+] add Del / Backspace to delete the selected NPC
- [=] hide the crosshair while the Cinema screen is open

## 6-9
- [+] add skipping of transparent cubes in the selection outline
- [=] animate boat paddles and dolphin swimming with the time slider

## 6-10
- [+] add falling block, item frame and painting NPCs
- [+] add the world settings panel
- [+] add a dropdown widget
- [=] fix ender dragon picking

## 6-11
- [+] add up / down facing for item frames and 8-step item rotation
- [=] fix hanging entities snapping away from the entered position

## 6-12
- [+] add player options: name tag, below-name text and cape
- [+] add swimming animation
- [+] add texture animation control

## 6-13
- [=] small fix to the slider widget

## 6-14
- [+] add custom cape images from `config/cinema/capes`
- [+] add NPC face icons and row icons in the list
- [+] add world rule settings

## 6-15
- [+] add world time control
- [=] fix texture animation freezing and crouching player render offset

## 7-1
- [=] rewrite the selection outline with a dedicated render target and shader
- [+] add saved world settings
- [=] improve player cape and skin model fallback

## 7-2
- [+] add the Cinema Wand (`/cinema wand`)
- [+] add the NPC equipment creative screen that never changes the real inventory
- [+] add entity export (`/cinema entities`)
- [+] add a blurred selection outline

## 7-3
- [+] add client-side time and weather overrides

## 7-4
- [+] add toggles for choosing which elements are rendered
- [+] add a wand texture

## 7-5
- [=] reorganize source files into packages

## 7-6
- [=] reorganize UI widgets and panels into packages
- [=] change wand interaction: click an NPC to edit it, right-click empty space for world settings
- [-] remove the old world rules and world time classes

## 7-7
- [+] add protection so the wand cannot be moved into containers
- [+] add a wand tooltip
- [=] redesign the render toggle screen as an icon grid
- [=] mute rain sound and freeze weather scrolling under overrides

## 7-8
- [+] add render toggles for block entities, beacons, HUD and name tags

## 7-9
- [+] add slide-in screen animations
- [+] add translation support
- [=] change arm swing to a 0-100% progress value (old saves are converted)

## 7-10
- [=] minor cleanup across screens and panels

## 7-11
- [+] add a CSV table (`entities.csv`) for per-entity flags and equipment layouts
- [+] add English and Japanese language files
- [+] add "Cinema installed" splash text and a Cinema button in the pause menu
- [-] remove the temporary blank screen

## 7-12
- [+] add entity flag table entries
- [=] skip rebuilding the mob catalog when the language has not changed

## 7-13
- [+] add emoji labels and a checkbox style with aligned text (committed twice)

## 7-14
- [+] add a collapsible left panel with square dock buttons and an opening animation

## 7-15
- [=] update the TODO list

## 7-16
- [=] redesign the right panel into scrollable, collapsible sections with Basic / Adjustment tabs
- [+] add highlighting for values changed from their defaults

## 7-17
- [+] add whole-model X / Z rotation
- [=] merge position and orientation into a Transform section with X / Y / Z fields and dragging

## 7-18
- [=] reorganize the equipment, modifier and animation sections of the right panel

## 8-1
- [+] add per-part editing (position offset, rotation, scale, visibility) including held items

## 8-2
- [+] add highlighting of the selected part in the world

## 8-3
- [+] add move / rotate / scale gizmo axes for the selected part
- [+] add tooltips

## 8-4
- [+] add an archive file to the repository
- [-] remove the automatic animation profile

## 8-5
- [-] remove the accidentally added archive file
- [+] add a left parts list panel with a dock button and a minimize button

## 8-6
- [=] rework the NPC delete button and confirmation text

## 8-7
- [=] fix clicks and hover on widgets outside the visible scroll area

## 8-8
- [=] polish theme, confirm dialog and panel labels

## 8-9
- [+] add theme color generation from a single base color

## 8-10
- [+] add a gizmo mode bar at the bottom center of the screen

## 8-11
- [+] add gizmo editing for held items
- [=] allow shift-clicking the trash slot in the equipment creative screen

## 8-12
- [+] add moon phase control
- [=] refine held item highlighting and gizmo placement

## Fix Cinema creative inventory item handling
- [=] fix the NPC equipment creative screen so it only copies items and never changes the player inventory

## Allow wand quick move in vanilla creative inventory
- [=] fix shift-clicking the wand in the normal inventory and vanilla creative screen

## 8-13
- [+] add collapsible sections to the world settings panel

## 8-14
- [=] simplify the wand container guard

## 8-15
- [=] small fix to inventory slot handling

## 8-16
- [+] add particle freezing while textures are frozen
- [=] retry failed skin downloads and fetch them one at a time

## 8-17
- [+] add a cape selection screen backed by `capes.csv`

## 8-18
- [=] fix quoted values when reading the cape CSV

## 8-19
- [=] fix cape textures not being picked up by the renderer

## 8-20
- [+] add villager and zombie villager profession, type and level
- [+] add a settings screen with theme color, panel opacity and a color picker

## 8-21
- [+] add scrollable panels
- [=] hide the fire option for fire-immune mobs

## 8-22
- [=] fix label and divider drawing in the right panel

## 9-1
- [+] add NPC groups with a tree list and group panel

## 9-2
- [+] add XYZ scale with a link toggle for parts
- [+] add color swatches with a popup palette in settings

## 9-3
- [=] redraw the settings (gear) icon

## 9-4
- [=] fix linked scaling when dragging the scale gizmo or passing through 0%

## 9-5
- [+] add gizmo axes for moving and rotating the whole NPC

## 9-6
- [+] add folder icons, group renaming and translated part names in the NPC list (committed twice)

## 9-7-fix
- [=] small fix to the right panel

## 9-8
- [=] fix hover effects showing under menus and dropdowns

## 9-9
- [+] add NPC list context menu actions (teleport, duplicate, move to group, delete group)

## 9-10
- [+] add drag reordering of NPCs and groups
- [+] add wand delivery through `/give` for operators outside creative mode
- [=] change teleport-to-NPC to move the client directly

## 9-11
- [+] add translations for the "add" tabs (mob search, username, history)

## 9-12
- [=] adjust section heading layout

## 9-13
- [+] add a scroll pane widget and use it for the right panel

## 9-13.fix-1
- [=] fix scroll pane handling in the edit screen

## 9-13.fix-2
- [=] fix the NPC tree list and remove leftover right panel code

## 9-14
- [+] add translations for all mob option names

## 9-15
- [+] add a world settings dock button that opens and closes the panel

## 9-16
- [=] fit panels on small screens and animate the gizmo mode bar

## 9-17
- [=] clean up mob profile option labels

## 9-18
- [+] add the enderman with a held block

## 10-1
- [+] add the group Ride mode (stack NPCs on top of each other)

## 10-2
- [+] add painting selection, "Face toward me" and player name tag / cape options

## 10-3
- [=] disable position editing for riding NPCs

## 10-4
- [+] add the group Fill mode (line, rectangle and circle clones)

## 10-5
- [=] make the base NPC the start of the shape, allow negative spacing and hollow shapes
- [-] remove the mob limit setting

## 10-6
- [=] rework Fill so real members take slots and the base NPC is hidden

## 10-7
- [+] add spawn threshold and position jitter to Fill

## 10-8
- [=] fix the group panel header and make its contents scrollable

## 10-9
- [+] add per-mob chance and threshold settings in Fill

## 10-10
- [+] add click selection, deletion and restoring of individual Fill clones

## 10-11
- [=] replace per-mob thresholds with a single hidden rate

## 10-12
- [=] adjust a dock button icon

## 10-13
- [+] add selection and deletion of real members placed by Fill

## 10-14
- [=] disable position editing for NPCs placed by a Fill slot

## 10-15
- [=] rename clone deletion to mob deletion and support real members

## 10-16
- [=] fix part gizmo axis updates

## 10-17
- [=] small wand and renderer changes

## 10-18
- [=] draw gizmo axes in screen space using the real projection, beneath the panels

## 10-19
- [+] add "Look at a point" for Fill groups

## 10-20
- [=] fix widgets showing through during the slide animation

## 10-21
- [+] add fade animations when opening and closing panels

## 10-22
- [=] adjust panel and section card layout

## 10-23
- [+] add translations for world settings and group panel texts

## 10-24
- [+] add locking and unlocking of NPCs

## 10-25
- [+] add a lock button icon and translated pose names

## 11-1
- [+] add block entity NPCs (chest, shulker box, bell, etc.) with open and swing controls

## 11-2
- [+] add the Gradle wrapper scripts
- [+] add rendering for blocks without a block entity

## 11-3
- [+] add a selection outline for block NPCs

## 11-4
- [+] add light emission for block NPCs

## 12-1
- [+] add camera NPCs with a camera view and field of view setting

## 12-2
- [=] fix the preview background using the fog color and its flipped orientation

## 12-3
- [=] fix missing terrain on the main screen caused by the preview render

## 12-4
- [+] add a camera preview window with a dock button, camera switching and "keep in game"

## 12-5
- [=] improve the text color hierarchy

## 12-6
- [=] capture the preview inside the frame with its own sky and fog targets

## 12-7
- [+] add a preview frame rate option

## 12-8
- [+] add per-camera aspect ratio and resolution

## 12-9
- [+] add moving and resizing of the preview window
- [=] fix preview frame pacing and interpolation

## 12-10
- [=] show gizmo axes and the mode bar together with the panels

## 12-12
- [+] add dock icon images, preview appear animation and right-click to open camera settings

## 12-13
- [=] update icons and preview window mouse handling

## 12-14
- [=] gray out the Parts button when the selected NPC has no parts

## 13-1
- [+] add entity shadow, cloud and fog settings linked with Sodium / Sodium Extra

## 13-2
- [=] fix terrain flickering with Sodium while the camera preview renders

## 13-3
- [+] add favorite mobs

## 13-4
- [+] add locked / unlocked icon images

## 13-5
- [+] add a compact (icons only) NPC list

## 13-6
- [+] add auto-hiding scrollbars with fade

## 13-7
- [+] add tooltips to the compact view and add buttons

## 14-1
- [+] add group export and import (JSON)

## 14-2
- [+] add OS file dialogs and drag & drop import for groups

## 14-3
- [=] use Shift to choose the export location

## 14-4
- [=] change deleting a group to also delete its NPCs, with confirmation

## 14-5
- [+] add a confirmation before importing dropped files

## 14-6
- [+] add a non-destructive confirm dialog for group export

## 14-7
- [=] update English texts

## 14-8
- [+] hide the Breeze Rod recipe toast while holding the wand

## 15-1
- [+] add the Cinema Wand as its own item (singleplayer only)

## 15-2
- [+] add direct NBT component editing for equipment items
- [-] remove the old wand tooltip mixin

## 15-3
- [=] update equipment screen sounds and overlay

## 15-4
- [+] add the equipment decoration screen (glint, armor trims, components)

## 15-5
- [+] add potion entities and potion type selection

## 15-6
- [+] add mouse button and Shift icons in hint texts

## 15-7
- [+] add tropical fish patterns and colors, and cod / salmon in-water setting

## 16-1
- [+] add particle NPCs

## 16-2
- [=] fix frozen particles not appearing
- [-] remove the recipe toast mixin

## 16-3
- [=] fix projectile NPCs disappearing when the camera is close

## 16-4
- [=] allow selecting an NPC while standing inside its hitbox

## 16-5
- [=] improve the cape selection screen and name tag & cape settings
- [=] add a center dot to the gizmo

## 17-1
- [+] add the Orient, Delete and Copy tools

## 17-2
- [+] add continuous following to the Orient Tool

## 17-3
- [+] add delete confirmation for the Delete Tool (Shift skips it)
- [=] make follow speed independent of frame rate

## 17-4
- [+] add usage descriptions with click icons to the tools
- [=] make followed NPCs face the player's position

## 17-5
- [+] add background colors for camera and particle rows in the NPC list

## 17-6
- [+] add camera names shown in the list and in the world

## 17-7
- [+] add block NPC support in Fill groups

## 18-1
- [+] add subgroups (nested groups)

## 18-2
- [+] add duplicating a group with its contents
- [=] ignore subgroups inside Fill / Ride groups

## 18-3
- [+] add key bindings and viewing the game through a camera

## 18-4
- [+] include subgroups in group export / import

## 18-5
- [=] keep groups when all NPCs are removed

## 18-6
- [+] add list icons for particle and camera NPCs

## 18-7
- [+] add a rule-of-thirds grid

## 18-8
- [=] change the camera keys to control the preview and let the open key close the screen

## 18-9
- [+] add custom width and height for camera resolution

## 18-10
- [=] show look-at point fields only when enabled

## 18-11
- [+] add collapsible sections to the group panel

## 18-12
- [=] make the group panel scrollbar thinner

## 18-13
- [=] clean up the settings screen texts

## 18-14
- [+] add transparency and glow color options with a color popup

## 18-15
- [+] add square icon toggle buttons for mob flags

## 18-16
- [=] change transparency to vanilla-style invisibility (armor and items stay visible)

## 18-17
- [+] add line wrapping in the confirm dialog

## 18-18
- [+] add Render and Output dock buttons with an (empty) output screen

## 18-19
- [=] fix particles placed with zero size or sliding when repositioned

## 18-20
- [+] add particle color and random color options

## 18-21
- [=] fix unsupported flag buttons becoming clickable in scroll panes

## 18-22
- [=] select particle NPCs by each particle instead of the whole range box

## 18-23
- [=] play the camera key sound only when the preview is open

## 19-1
- [+] add image NPCs

## 19-2
- [+] add JSON block model NPCs

## 19-3
- [+] add GUI screen NPCs

## 19-4
- [+] add items and text on GUI screen NPCs

## 19-5
- [+] add the GUI editor screen with slot detection and item search

## 19-6
- [+] add drag placement, recommended text positions and Shift / right-click removal to the GUI editor

## 19-7
- [+] add mouse wheel item count changes in the GUI editor
- [=] render placed items flat

## 19-8
- [=] change item pick up / drop / swap to behave like Minecraft

## 19-9
- [=] improve text field appearance and width in the GUI editor

## 19-10
- [+] add a placed text list and large 26x26 slot support

## 19-11
- [+] add a player model on inventory GUIs

## 19-12
- [=] fix crash, cape flapping and depth of the GUI player model

## 19-13
- [+] add text in GUI name input fields (e.g. anvil)

## 19-14
- [+] add HUD part NPCs (hotbar, hearts, armor, hunger, air, experience)

## 19-15
- [=] combine HUD parts into a single HUD image with per-part visibility, values and level

## 19-16
- [=] redesign HUD settings with per-part headings and stepped number fields

## 19-17
- [=] change the GUI editor removal sound

## 19-18
- [=] update the baby icon image

## 19-19
- [+] add the Move Tool

## 19-20
- [+] add indented sub-headings with guide lines in the right panel

## 19-21
- [=] adjust the tool usage text size

## 19-22
- [=] hide cape and override detail settings while they are turned off

## 20-1
- [+] add a custom sky image

## 20-2
- [+] add sky "follow the camera" mode, hide clouds and overlay the sky when a shader pack is on

## 20-3
- [+] add horizontal / vertical offset and width settings for the screen sky

## 20-4
- [-] remove the world-direction sky mode (keep the screen-fixed mode)

## 20-5
- [+] add biome look override

## 20-6
- [+] add biome types and Nether / End sky and atmosphere when overriding

## 20-7
- [+] add an option to hide biome particles
- [=] apply the fog setting to water, lava, Nether and End

## 20-8
- [=] keep original biome sounds and refine Sodium Extra fog linking

## 20-9
- [+] add a "raise shield" checkbox
- [-] remove some world panel notes

## 20-10
- [=] split player options into Name tag and Cape sections

## 20-11
- [+] add key bindings to use the tools without holding them

## 20-12
- [=] shorten equipment screen instructions using click icons

## 20-13
- [=] update the TODO list

## 20-14
- [=] fix right-click decoration in the equipment overlay

## 20-15
- [+] show the custom sky in dimensions without a sky (Nether)
- [=] release sky resources when leaving the world

## 20-16
- [=] match the fog color to the custom sky image

## 20-17
- [+] add a rounded corners setting

## 20-18
- [+] add a row spacing setting

## 20-19
- [=] change the default row spacing

## 20-20
- [+] add equipment slots for animals (saddle, horse armor, chest, carpet, wolf / nautilus armor, harness)

## 20-21
- [+] add 16-color dye sliders for cats, sheep, wolves and cushions

## 20-22
- [+] add mouse wheel fine adjustment on slider knobs

## 21-1
- [+] add automatic screenshots for every camera x shader pack combination

## 21-2
- [=] redesign the output screen with camera / shader cards

## 21-3
- [+] add screenshot progress HUD and failure reporting
- [+] add UI animations with an on / off setting

## 21-4
- [=] keep animation state across screen rebuilds and fix dock spacing

## 22-1
- [+] add per-face brightness for blocks and entities

## 22-2
- [=] change face brightness to a face darkness (black overlay) value

## 22-3
- [=] rewrite face darkness as a depth-based post effect

## 22-4
- [=] apply the face overlay before the hand is drawn

## 22-5
- [=] limit face darkness to the six NMS directions with color swatches

## 22-6
- [+] add face selection that highlights faces with the same direction

## 22-7
- [+] add face direction detection using NMS colors

## 22-8
- [+] add a hold key to switch rendering to NMS

## 22-9
- [+] add exact face detection with a separate normal render pass

## 22-10
- [-] remove the NMS hold key, NMS color detection and the angle slider
- [=] include translucent entities in normal detection

## 22-11
- [=] fix depth writing in the normal pass

## 22-12
- [=] replace six-direction darkness with right-click face rules

## 22-13
- [+] add a Render panel from the dock with an on-screen face selection hint
- [-] remove the exact detection checkbox

## 22-14
- [=] read the clicked face direction right after the normal pass

## 22-15
- [+] add per-face brightness alongside darkness and draw it with shader packs

## 22-16
- [=] merge black and brightness into one -100% to 100% value per face rule

## 22-17
- [+] add a hovered face preview row
- [=] fix a crash by drawing before Iris releases its render data

## 22-18
- [+] add a two-way slider for face rules
- [-] remove the face angle setting (fixed at 1°)

## 22-19
- [=] update face brightness texts

## 22-20
- [=] restore the Iris render phase after the extra normal pass

## 22-21
- [-] remove the shader pack limitation notice for adding faces

## 22-22
- [=] fix many issues: skin retry, JPG image loading, cape ID collisions, per-world cleanup and saving

## 22-23
- [+] add click-to-type slider values, Shift+click reset and live field updates while dragging gizmos

## 22-24
- [+] add screen color adjustment (brightness, saturation, luminance, hue)

## 22-25
- [+] add a tone curve editor

## 22-26
- [+] add typed input for slider values and a per-channel tone curve reset

## 22-27
- [=] draw the tone curve with anti-aliasing

## 22-28
- [=] draw gizmo lines with anti-aliasing

## 22-29
- [+] add show / hide per NPC and a "⋮" row menu

## 22-30
- [+] add per-NPC opacity

## 22-31
- [+] add a clone limit for Fill with a manual release button

## 22-32
- [=] fix gizmo flickering and reduce camera preview rendering cost

## 23-1
- [+] add rim light for living NPCs

## 23-2
- [=] rewrite rim light as a screen-space edge pass that also works with shader packs

## 23-3
- [+] add rim light taper and blur, and show rim light in the preview

## 23-4
- [+] add a rim light on / off option and support block and model NPCs

## 23-5
- [+] add "cut" export (each NPC alone with transparency, plus terrain)

## 23-6
- [=] save render toggles per world

## 23-7
- [+] add drawing shadow / light lines on faces

## 23-8
- [=] change face lines to a two-point band with point markers
- [-] remove the line width setting

## 23-9
- [+] add dragging of face line points
- [=] keep both points on the same face

## 23-10
- [=] fix rim light showing through walls

## 23-11
- [+] add rim light color

## 23-12
- [=] gray out the Parts button frame when parts cannot be used

## 23-13
- [=] fix clicks overlapping between the camera preview and panels

## 23-14
- [=] stop the mouse wheel from moving sliders

## 23-15
- [+] add undo / redo (Ctrl+Z / Ctrl+Y)

## 23-16
- [+] add a trash icon button and an "Open the parts panel" button
- [=] improve how undo steps are grouped

## 23-17
- [=] center the trash icon

## 23-18
- [+] add a solid color sky (green screen)

## 23-19
- [=] make color rows match the checkbox row style

## 23-20
- [+] add background blur (depth of field) for camera NPCs

## 23-21
- [=] fix depth of field with shader packs

## 23-22
- [+] apply depth of field to cut exports with soft edges

## 23-23
- [+] add a gallery screen for exported screenshots with search and size control

## 23-24
- [=] fit the dock on small screens
- [+] add filename tooltips, a close button and Esc to go back in the gallery

## 23-25
- [=] apply NPC opacity to block entities and items, and color adjustment to rim light

## 23-26
- [=] rework cut export to keep NPC color and transparency
- [=] rework NPC opacity rendering
- [-] remove the old cape opacity mixin

## 23-27
- [+] add an "Auto" preview frame rate
- [=] reduce camera preview rendering cost

## 23-28
- [+] add a separate Iris shader pipeline for the camera preview

## 23-29
- [+] add a README
- [+] add performance settings (preview fps, separate pipeline, shadow thinning, UI sounds, bug workaround)

## 23-30
- [=] recover cleanly when a camera render throws, and fix "Render list is full"

## 23-31
- [=] fix the solid color sky turning black near the horizon with shader packs

## 23-32
- [+] add TROUBLESHOOTING.md
- [+] split the Render panel into Rendering / Color / Brightness tabs
- [+] add a shader pack warning and translations for the render item screen
- [-] remove the fog scale slider

## 23-33
- [=] fix the custom image sky turning black with shader packs
- [=] remove "(green screen)" from the solid color sky label

## 23-34
- [+] add a right-click menu (open folder, copy, delete) and a folder button to the gallery
- [+] add macOS / Linux support for file dialogs and clipboard copy

## 23-35
- [+] export a full composed shot together with cut layers

## 23-36
- [+] add selecting NPCs by clicking them in the world

## 23-37
- [+] add the WorldPick class that was missing from 23-36

## 23-38
- [+] add CHANGELOG.md

## 23-39
- [+] add the Japanese changelog (CHANGELOG.ja.md)
- [-] remove conversion of old save formats (arm swing, Fill spacing / hidden rate, face brightness, save file names)
- [-] remove the dev mode and the mob icon tuner
- [-] remove the temporary and diagnostic commands

## 23-40
- [+] add the Snowball Showdown capes (Pounce, Winter Wings, Cold Shoulder, Avalanche)
- [+] add a text field and send button to the "Other" settings section, matched by hash
- [=] move the remaining developer commands to that text field
- [=] fix a build error left in 23-39 (entity export)

## 23-41
- [=] merge world settings into the Render panel as World / Color / Brightness tabs, with a single dock button
- [=] make wand, teleport, link and spear attack texts translatable

## 24-1
- [+] blur the right side of the screen and show a title while the right panel is closed

## 24-2
- [+] add a logo image to the title

## 24-3
- [+] add a Discord button and an author link to the logo screen

## 24-4
- [=] give the Discord button a raised look

## 24-5
- [+] add player pose presets shown as cards with previews

## 24-6
- [=] fix held items not following an edited arm
- [=] list held items under the arm in the parts list
- [=] round the corners of the logo screen button

## 24-7
- [=] draw pose previews from their angles so they stay sharp
- [-] remove the pose preview images

## 24-8
- [+] add a glow spread and its width to rim light
- [=] fix rim light looking like a line at high blur

## 24-9
- [=] smooth jagged rim light edges

## 24-10
- [=] fix spark-like spots in the rim light glow

## 24-11
- [=] fix rim light taper having little effect and raise its limit to 200%
- [=] make the icons on mob flag buttons slightly smaller

## 24-12
- [+] add 18 more pose presets
- [=] change the rim light defaults

## 24-13
- [+] add block cracks with selectable stages, and the Crack Tool
- [=] fix outlines of GUI and similar NPCs staying yellow after closing Cinema

## 24-14
- [+] add undo, redo and outline visibility buttons to the bottom bar

## 24-15
- [+] add Modrinth, terms and close buttons to the logo screen
- [=] read the displayed version from the mod metadata

## 24-16
- [=] update the Discord and Modrinth links

## 24-17
- [+] add terms of use readable inside the mod (Japanese and English)
- [+] add a button to reopen the closed logo screen
- [=] change the license to All Rights Reserved

## 24-18
- [+] add SVG icon support and use it for the Discord and Modrinth icons
- [+] add translations for the logo screen and Discord button texts

## 24-19
- [=] fix the F3 crosshair and hitbox lines showing in previews and exports

## 24-20
- [=] fix glowing outlines missing from previews and exports

## 24-21
- [+] add selecting several gallery images to copy or delete at once

## 24-22
- [+] add saving, exporting and importing of poses
- [+] add layered PSD / XCF files for cut exports
- [=] move deleted gallery images to the recycle bin
- [=] allow placing cracks up to 32 blocks away, and show them up to 128 blocks away in previews and exports
- [=] fix cracks showing in the NPC images of cut exports
- [=] fix overlapping rim-lit NPCs taking the color of the NPC behind
- [=] reduce the cost of the rim light glow in previews
- [=] fix the Sodium Extra fog distance being lost after turning fog off and on

## 24-23
- [+] show loaded companion mods (Sodium, Sodium Extra, Iris) on the logo screen
- [=] delete a screenshot folder once its last image is deleted
- [-] remove the link from the author name on the logo screen

## 24-24
- [+] add usage data sending (on by default), with a notice on first launch and a switch under "Other" in settings
- [+] add the server and dashboard that receive usage data (`stats-worker`)
- [=] describe usage data in the terms and README

## 24-25
- [+] add an English view to the usage dashboard
- [=] strip unneeded metadata from images to reduce their size
- [-] remove the accidentally added `package-lock.json`

## 24-26
- [+] add an MCP server so AI apps can place, edit, delete and photograph things and change the world look (turn it on under "Other" in settings)
- [+] add a button that copies the connection setup for AI apps
- [+] support undo / redo for changes in the Render panel (World, Color, Brightness)
- [=] fit the settings screen on short windows
- [=] describe AI access in the terms and README

## 24-27
- [+] add an in-game setup guide for AI access (MCP), opened under "Other" in settings
- [=] move the connection-copy buttons to the setup guide
- [=] fix the sky and lighting not updating when AI changes time or weather while the game is paused

## 25-5
- [+] add ChatGPT (desktop app) and Codex CLI steps to the AI access (MCP) setup guide and README
- [=] rework the AI access setup guide: pick an app on the left, follow numbered steps, and turn access on or copy each value on the same screen
- [=] correct where to open the Claude Desktop config file
- [+] show the text to add to `claude_desktop_config.json` in the setup guide

## 25-7
- [+] add random skins for players (picks a numeric username from 100 to 10000)
- [+] add a random skin for each player in Fill groups, with a reroll button and a skin field for the selected clone
- [+] allow changing the skin of a placed player

## 25-8
- [+] show the progress of finding and loading skins in the bottom right corner
- [=] leave out the default skins (Steve, Alex and the others) when picking random skins

## 25-9
- [=] rework the output screen into three steps (cameras, shaders, settings) with the number of images shown next to the start button
- [=] show the camera, part and shader under each picture in the gallery, and group pictures by date
- [+] add copy, folder, delete and a picture strip to the enlarged view in the gallery
- [+] add a button to select all pictures of one session, and a button to open the gallery from the output screen

## 25-10
- [+] add favorites (stars) to the shader list in the output screen; starred shaders come first
- [=] replace the waiting time settings with "Automatic" (default) and "Set seconds", and explain what each time is for

## 25-11
- [+] add favorites (stars) for players, on the add screen and next to the skin field
- [+] add a slider to open elytra wings
- [=] fold elytra wings the way they look on a standing or sneaking player
- [+] remove a player from the history with Shift+click (favorites cannot be removed)

## 25-12
- [+] move between input fields with Tab and Shift+Tab
- [-] remove the favorite star next to the skin field of a placed player

## 25-13
- [+] show the number of NPCs next to each world and server name in the selection screens
- [+] play a sound when moving between input fields with Tab

## 25-14
- [+] save the sky (with clouds) as its own image in cut, and make the sky transparent in the terrain image
- [-] remove the "created by" line under the logo
- [=] fix the custom sky image turning black behind glass while a shader pack is in use
- [=] make glass see-through in the terrain image of cut instead of keeping the sky color
- [=] fix streaks of light and broken face brightness after turning a shader pack on or off while playing

## 25-15
- [+] choose what cut saves: NPCs, the terrain, the sky and the full shot
- [=] do not save images of NPCs that are out of view
- [=] fix lines, texts and particles in front of glass being hidden by the sky
- [=] fix random skins never being found again after one that cannot be read
- [=] undo a random skin separately from what you did while it was being searched for
- [=] stay on the player tab when a random player is added
- [=] keep a broken favorites file instead of overwriting it, and ignore case in player favorites
- [=] fix images opened in the gallery while they are being saved staying unreadable
- [=] free the graphics memory used for large screenshots

## 25-16
- [=] split the brightness tab into faces and lines, with shorter descriptions and the number of items in the headings
- [=] picking faces and drawing lines are now separate modes
- [-] remove the favorite star from the skin of a selected clone

## 25-17
- [+] add a gallery button to the pause menu
- [=] show the NPC count of worlds and servers in parentheses
- [=] highlight only the face where the second point of a line can be placed
- [=] fix the custom sky image turning black behind translucent NPCs while a shader pack is in use
- [-] remove the note about Sodium and Sodium Extra from the render section

## 25-18
- [+] warn when Sodium or Iris is not installed, on joining a world with NPCs or placing the first NPC
- [=] fix terrain missing from cameras without Sodium when you cannot see it from where you stand
- [=] fix face and line brightness not working on terrain without Sodium
- [=] hide the shader settings without Iris

## 25-19
- [+] turn the warning about missing mods on or off in the settings
- [=] fix terrain and NPCs disappearing after changing the biome without Sodium
- [=] remove the spaces inside the parentheses of the NPC count
- [+] recommend Sodium Extra as well
- [=] make the warning about missing mods easier to read

## 25-20
- [=] clean up the code comments and write them in English
- [=] use imports instead of fully qualified class names

## 25-21
- [+] add a dev mode that writes details to the log. It is off after a restart
- [=] write the existing diagnostic logs only in dev mode
- [=] fix the log filling up with warnings about NPCs whose entity type no longer exists
- [=] fix old entities staying in memory after their chunk is loaded again
- [=] fix hidden Fill clones being selectable in the world
- [=] fix one kind of circle mark being ignored in entities.csv
- [=] fix Japanese messages showing in other languages
- [=] fix a crash when groups in the save file contain each other

## 25-22
- [+] delete the held item when you drop it outside of the equipment inventory
- [+] add sounds for picking up and deleting items there
- [=] fix copying items from the hotbar not working in the item list tabs
- [=] change the default key of the camera preview to X and leave the tool keys unassigned
- [=] shorten the names of the tool keys
- [=] update the ChatGPT steps of the AI access guide

## 25-23
- [+] let AI apps set rim lights for several NPCs at once
- [+] let AI apps change the tone curve, face brightness, sky image, clouds, entity shadows, frozen textures and what is drawn
- [+] tell AI apps how to compose, light and grade a shot

## 25-24
- [=] save color grading and tone curves per world

## 25-25
- [=] save time, weather, moon, sky, biome, fog, frozen textures and face brightness per world

## 25-26
- [+] add a slider for the brightness of the world, from 0% to 500% (full bright)

## 25-27
- [=] fix the brightness of the world having no effect with shaders
- [=] translate the label of the brightness slider

## 25-28
- [=] give AI apps fixed steps for finishing a picture, with values for world brightness, face brightness, rim light and color
- [+] tell AI apps with every screenshot which light and color settings are still untouched
