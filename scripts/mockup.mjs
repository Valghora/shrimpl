#!/usr/bin/env node
// The parts of Shrimpl's screens for mockups (AGENTS.md, "Mockups"), as HTML in the app's own colors, sizes, shapes, icons and
// texts. Each value is read from the code, or from the design standard, so a mockup can't show a part as it isn't.
//
//   import {parts, picture} from '<repository>/scripts/mockup.mjs';
//   const p = parts();
//   await picture('/tmp/mock', [['After Allow', p.screen('Settings', [p.section('About', 'ic_section_about', [
//     p.item(p.text('update_current', '1.7.1'), {summary: p.text('update_up_to_date'), tone: 'SUCCESS',
//       end: p.button('status', p.text('action_check'), {tone: 'SUCCESS'})}),
//   ])], {message: p.message('SUCCESS', p.text('update_allowed'))})]]);     writes /tmp/mock.jpg
//
//   node scripts/mockup.mjs --check    fails when a value, an icon or a text that the parts need is no longer in the code
//   node scripts/mockup.mjs <file>     a picture of every button and other part, to compare with a device
//
// A part that isn't here is added here from its composable, not drawn in the mockup. MOCKUP_FONTS is a folder with
// Roboto-Regular.ttf, Roboto-Medium.ttf and Roboto-Bold.ttf; without it the text is in the computer's own font.
import fs from 'node:fs';
import {createRequire} from 'node:module';
import path from 'node:path';
import {fileURLToPath, pathToFileURL} from 'node:url';

const ROOT = path.join(import.meta.dirname, '..');
const UI = 'shrimpl/src/main/java/com/valghora/shrimpl/ui/';
/** The texts of the standard build alone, which mockups show. */
const STANDARD_TEXTS = 'shrimpl/src/standard/res/values/strings.xml';
const ASSETS = '.claude/skills/ui-design-standard/assets/compose/';
const read = (file) => fs.readFileSync(path.join(ROOT, file), 'utf8');

/** What [pattern] captures in [file]. A value that moved or changed its form stops the mockup instead of being guessed. */
function value(file, pattern) {
  const found = read(file).match(pattern);
  if (!found) throw new Error(`mockup: ${file} has nothing like ${pattern}; say here where the value is now`);
  return found[1];
}

/** A size of a composable, by the name of its constant. */
const dp = (file, name) => Number(value(UI + file, new RegExp(`val ${name}\\b[^=\\n]*= ([\\d.]+)\\.dp`)));

/** The classes of the parts, which only the parts write: they add [OWN] to each. */
const OWN = 'part';
const BY_HAND = /class="(button|item|group|title|switch|choice|field|dialogfield|step|card|dialog|tile|tonal|view|iconbutton|sheet|menu|widget|screen|apptile|pane)\b/g;
/** Stops a mockup that draws a part by hand, or a field as an input: it would miss what the standard says of that part. */
function noneByHand(given) {
  const found = JSON.stringify(given)?.replaceAll('\\"', '"').match(new RegExp(`${BY_HAND.source}|<(input|textarea|button|select)\\b`));
  if (found) throw new Error(`mockup: "${found[1] ?? found[2]}" is drawn by hand; use the part of parts() for it, or add one here from its composable`);
}

const escape = (text) => String(text).replace(/&/g, '&amp;').replace(/</g, '&lt;');

/** The parts, in the dark theme or, with [light], the light one. */
export function parts({light = false} = {}) {
  const palette = value(`${ASSETS}DesignTheme.kt`, new RegExp(`val ${light ? 'Light' : 'Dark'}Palette = \\w+\\(([\\s\\S]*?)\\n\\)`));
  const roles = Object.fromEntries([...palette.matchAll(/(\w+) = Color\(0xFF(\w{6})\)/g)].map(([, role, hex]) => [role, `#${hex}`]));
  const role = (name) => roles[name] ?? (() => { throw new Error(`mockup: no color role ${name}`); })();

  // Tone in Notice.kt: a status's shades, and which of them a badge, a text and a card have.
  const notice = read(`${UI}common/Notice.kt`);
  const shades = (tone) => {
    const line = value(`${UI}common/Notice.kt`, new RegExp(`\\n    ${tone}\\((.*)\\),\\n`));
    return line === 'null' ? null : Object.fromEntries([...line.matchAll(/(\w+) = Color\(0xFF(\w{6})\)/g)].map(([, name, hex]) => [name, `#${hex}`]));
  };
  const tonal = {back: role('secondaryContainer'), front: role('onSecondaryContainer')};
  const badge = (tone) => {
    const s = tone && shades(tone);
    if (!s) return tonal;
    return light ? {back: s.pastel, front: s.deep} : {back: s.bright, front: s.darkest};
  };
  const tint = (tone) => { const s = shades(tone); return s ? (light ? s.deep : s.pastel) : role('secondary'); };
  const card = (tone) => {
    const s = shades(tone);
    return {back: role('surfaceContainerHighest'), text: role('onSurface'), icon: s ? (light ? s.onCard : s.bright) : role('onSurfaceVariant'), button: role('primary')};
  };

  // AppShapes in Shapes.kt, by role.
  const corner = (name) => {
    const shape = value(`${UI}theme/Shapes.kt`, new RegExp(`val ${name}\\b[^=\\n]*= (.+)`));
    const size = shape === 'CircleShape' ? '999' : shape.match(/^(?:RoundedCornerShape\()?([\d.]+)\.dp/)?.[1];
    if (!size) throw new Error(`mockup: the shape ${name} is ${shape}`);
    return `${size}px`;
  };

  const text = (name, ...values) => {
    let found = value(`shrimpl/src/${read(STANDARD_TEXTS).includes(`<string name="${name}"`) ? 'standard' : 'main'}/res/values/strings.xml`, new RegExp(`<string name="${name}"[^>]*>([^<]*)</string>`)).replace(/\\(['"@?])/g, '$1').replace(/&amp;/g, '&');
    values.forEach((v, i) => { found = found.replace(`%${i + 1}$s`, v); });
    return found;
  };
  const svg = (box, body, size) => `<svg width="${size}" height="${size}" viewBox="${box}">${body}</svg>`;
  /** An icon by its name in Symbols, ErrorIcon or CautionIcon, or by the name of its drawable. A proposed one is given as its SVG. */
  const icon = (name, size = 24) => {
    if (name.startsWith('<svg')) return name;
    const special = notice.match(new RegExp(`val ${name}: ImageVector = toneIcon\\("\\w+", "([^"]+)"`));
    if (special) return svg('0 0 24 24', `<path d="${special[1]}"/>`, size);
    if (!/^(site_)?ic_/.test(name)) return svg('0 0 960 960', `<path d="${value(`${UI}common/Symbols.kt`, new RegExp(`"${name}",\\s*"([^"]+)"`))}"/>`, size);
    const xml = read(name.startsWith('site_') ? `webapp-runtime/src/main/res/drawable/${name}.xml` : `shrimpl/src/main/res/drawable/${name}.xml`);
    const box = ['Width', 'Height'].map((side) => xml.match(new RegExp(`viewport${side}="([\\d.]+)"`))[1]);
    const move = ['X', 'Y'].map((axis) => xml.match(new RegExp(`translate${axis}="([-\\d.]+)"`))?.[1] ?? 0);
    const paths = [...xml.matchAll(/pathData="([^"]+)"/g)].map(([, d]) => `<path d="${d}"/>`).join('');
    return svg(`0 0 ${box.join(' ')}`, `<g transform="translate(${move.join(' ')})">${paths}</g>`, size);
  };

  // Sizes that Material's components have, which the code doesn't name: a button 40 tall with 24 at its sides, a text button with 12.
  const mainHeight = dp('common/NewWebAppButton.kt', 'NEW_APP_BUTTON_HEIGHT');
  const kinds = {
    /** MainActionButton, floating at the bottom end of My Apps: a [symbol], and "New" and the thing. */
    main: {height: mainHeight, side: 20, start: 16, back: role('primary'), front: role('onPrimary'), shadow: true},
    /** The other floating one over it, such as Update all. */
    second: {height: mainHeight, side: 20, start: 16, back: tonal.back, front: tonal.front, shadow: true},
    /** ActionButton, floating at the bottom end of a page: a [symbol] and a verb. */
    action: {height: 40, side: 24, start: 16, back: role('primary'), front: role('onPrimary'), shadow: true},
    /** SideActionButton, the way out beside that. */
    side: {height: 40, side: 12, back: 'transparent', front: role('primary')},
    /** The one that carries on, in a sheet. */
    filled: {height: 40, side: 24, back: role('primary'), front: role('onPrimary')},
    /** At the end of a settings item, in the colors of its status, or tonal without one. */
    status: {height: 40, side: 24},
    /** All others, and all in popups and dialogs. */
    text: {height: 40, side: 12, back: 'transparent', front: role('primary')},
  };
  /** [sizeOf] proposes a button in the size of another kind. */
  const button = (kind, label, {tone, symbol, color, sizeOf} = {}) => {
    const {height, side, start} = kinds[sizeOf ?? kind] ?? {};
    const looks = kinds[kind];
    if (!looks || !height) throw new Error(`mockup: no button ${kind}; there are ${Object.keys(kinds).join(', ')}`);
    const {back, front} = kind === 'status' ? badge(tone) : looks;
    return `<div class="button" style="height:${height}px;padding:0 ${side}px 0 ${start ?? (symbol ? 16 : side)}px;${looks.shadow ? 'box-shadow:0 2px 6px #0006;' : ''}background:${back};color:${color ?? front};border-radius:${corner('Control')}">${symbol ? icon(symbol, 18) : ''}${escape(label)}</div>`;
  };

  const settings = 'common/SettingsItems.kt';
  const item = (title, {summary, tone, detail, end = '', symbol, off = false} = {}) =>
    `<div class="item${off ? ' off' : ''}">${symbol ? icon(symbol) : ''}<div class="grow"><b>${escape(title)}</b>${summary ? `<p${tone ? ` style="color:${tint(tone)}"` : ''}>${escape(summary)}</p>` : ''}${detail ? `<p>${escape(detail)}</p>` : ''}</div>${end}</div>`;
  /** Items as SettingsSection, or without a [title] as SettingsGroup. */
  const section = (title, symbol, items) => `${title ? `<div class="title">${icon(symbol)}${escape(title)}</div>` : ''}<div class="group">${items.join('')}</div>`;
  const toggle = (on) => `<div class="switch${on ? ' on' : ''}"><i>${on ? icon('Check', 16) : ''}</i></div>`;
  const choice = (label) => `<div class="choice">${escape(label)}${icon('KeyboardArrowDown')}</div>`;

  /** One of the options of which the user picks one, as OptionCard lays it out. */
  const optionCard = (name, detail, symbol, selected) =>
    `<div class="item option${selected ? ' chosen' : ''}">${icon(symbol)}<div class="grow"><b>${escape(name)}</b><p>${escape(detail)}</p></div>${selected ? icon('Check') : '<span style="width:24px"></span>'}</div>`;
  /** A page's text field with [value] in it and its round button. Empty, it has the label alone, and its button can't be used. */
  const field = (label, value, symbol) => `<div class="field${value ? '' : ' empty'}"><div class="grow">${value ? `<small>${escape(label)}</small>${escape(value)}` : escape(label)}</div><div class="round">${icon(symbol)}</div></div>`;
  /**
   * The text field of a dialog, as AppTextField inDialog and the web apps' dialogField: its label is the title's words. Empty it has the label alone;
   * [typing] gives it the edge.
   */
  const dialogField = (label, value, {typing = false} = {}) =>
    `<div class="dialogfield${typing ? ' typing' : ''}">${value || typing ? `<small>${escape(label)}</small><span>${escape(value)}</span>` : `<span class="resting">${escape(label)}</span>`}</div>`;
  /** A step of the search or of a build, by its state in StepState. */
  const step = (label, state) => {
    const mark = {DONE: () => `<span style="color:${tint('SUCCESS')}">${icon('CheckCircle')}</span>`, FAILED: () => `<span style="color:${tint('ERROR')}">${icon('ErrorIcon')}</span>`,
      CURRENT: () => `<i style="border:${dp('common/StepLine.kt', 'SPINNER_LINE')}px solid ${role('primary')};border-bottom-color:transparent"></i>`, WAITING: () => `<i style="border:2px solid ${role('outline')}"></i>`}[state]();
    return `<div class="step"${state === 'WAITING' ? ` style="color:${role('onSurfaceVariant')}"` : ''}>${mark}${escape(label)}</div>`;
  };

  /** A message or a notice, as ToneCard lays it out: one button beside a short text, more under it. */
  const message = (tone, words, buttons = []) => {
    const {back, text: front, icon: mark, button: label} = card(tone);
    const symbol = {SUCCESS: 'CheckCircle', ERROR: 'ErrorIcon', CAUTION: 'CautionIcon'}[tone] ?? 'Info';
    const row = buttons.map((b) => button('text', b, {color: label})).join('');
    const under = buttons.length > 1 || words.length > 60 && buttons.length > 0;
    return `<div class="card" style="background:${back};color:${front};border-radius:${corner('Notice')}"><div class="line"><span style="color:${mark}">${icon(symbol)}</span><span class="grow">${escape(words)}</span>${under ? '' : row}</div>${under ? `<div class="row">${row}</div>` : ''}</div>`;
  };
  /** A dialog with its text buttons. With [cancel], a question with two answers: that one is apart, at the start. */
  const dialog = (title, words, buttons, {cancel} = {}) =>
    `<div class="scrim"></div><div class="dialog"><h2>${escape(title)}</h2><p>${escape(words)}</p><div class="row">${cancel ? `<div class="apart">${button('text', cancel)}</div>` : ''}${buttons.map((b) => button('text', b)).join('')}</div></div>`;
  /** A dialog that edits a value or a name, as SettingDialog and the web apps' askName: Cancel and Okay under its field. */
  const editDialog = (title, value, {typing = false, label = title} = {}) =>
    `<div class="scrim"></div><div class="dialog"><h2>${escape(title)}</h2>${dialogField(label, value, {typing})}<div class="row">${button('text', text('action_cancel'))}${button('text', text('action_ok'))}</div></div>`;
  const buttonFade = dp('common/Sheets.kt', 'BUTTON_FADE');
  const buttonMargin = dp('common/Sheets.kt', 'BUTTON_MARGIN');
  const barHeight = dp('common/FormColumn.kt', 'BAR_HEIGHT');
  /**
   * A page of a phone: [body], and over it a [message], a [dialog] or [floating] buttons. It is scrolled to its end, or by [from].
   * [fade] is how far what scrolls fades out over buttons [room] tall, and is there without buttons as well on a page that can have them.
   */
  const screen = (title, body, {icons = [], message: said = '', dialog: asked = '', floating = '', width = 412, height = 720, status = 36, from, fade = floating ? buttonFade : 0, room = dp('common/Sheets.kt', 'ACTION_BUTTON_ROOM')} = {}) => {
    const covered = fade ? fade + room + buttonMargin : said ? dp('common/ToneCard.kt', 'MIN_HEIGHT') + dp('common/MessageCard.kt', 'MESSAGE_MARGIN') + 24 : 24;
    const place = from === undefined ? `bottom:0;padding-bottom:${covered}px` : `top:${status + barHeight - from}px`;
    const atTop = from === 0;
    const color = role('surface');
    return `<div class="screen" style="width:${width}px;height:${height}px"><div class="page" style="${place}">${body.join('')}</div>${fade ? `<div class="fade" style="height:${covered}px;background:linear-gradient(${color}00,${color}F0 ${0.7 * (fade + buttonMargin)}px,${color} ${fade + buttonMargin}px)"></div>` : ''}`
      + `<div class="bar" style="height:${status + barHeight}px;padding-top:${status}px;${atTop ? `font-size:32px;line-height:40px;background:${color}` : ''}">${icon('ArrowBack')}<span class="grow">${escape(title)}</span>${icons.map((i) => icon(i)).join('')}</div>${said || floating ? `<div class="bottom">${floating}${said}</div>` : ''}${asked}</div>`;
  };

  const HOME = 'home/HomeScreen.kt';
  const NAVIGATION = 'ShrimplNavigation.kt';
  const tileIcon = dp(HOME, 'TILE_ICON_SIZE');
  /** An app as a tile of My Apps, as AppTile: its [name] and [image], the picture of its icon. */
  const appTile = (name, image, {selected = false} = {}) =>
    `<div class="apptile" style="background:${role(selected ? 'surfaceContainerHighest' : 'surfaceContainer')}"><img src="${image}" alt="">${escape(name)}</div>`;
  /**
   * A window with two panes, as PaneCard: My Apps with [tiles], and the page [title] with [body] and [floating] buttons in the page's column. New app
   * isn't there beside the page that it opens ([creates]). [top] is what the status or title bar takes, [bottom] what the navigation bar does.
   */
  const twoPanes = (tiles, title, body, {icons = [], floating = '', creates = false, width = 1280, height = 800, top = 24, bottom = 0} = {}) => {
    const margin = dp('common/PaneCard.kt', 'PANE_MARGIN');
    const over = top + dp('common/PaneCard.kt', 'PANE_TOP_MARGIN');
    const list = dp(NAVIGATION, width < 1600 ? 'LIST_PANE_WIDTH' : 'WIDE_LIST_PANE_WIDTH') - margin;
    const inset = dp(HOME, 'TILE_INSET');
    const gap = dp(HOME, 'GRID_GAP');
    const across = Math.floor((list - 2 * inset + gap) / (dp(HOME, 'WIDE_MIN_TILE_WIDTH') + gap));
    const page = width - 2 * margin - list - dp(NAVIGATION, 'PANE_GAP');
    const side = Math.max(24, (page - dp('common/FormColumn.kt', 'MAX_COLUMN')) / 2);
    const bar = (name, edge, symbols) => `<div class="panebar" style="padding:0 ${edge}px"><span class="grow">${escape(name)}</span>${symbols.map((i) => icon(i)).join('')}</div>`;
    const pane = (edge, wide, inside) => `<div class="pane" style="${edge}:${margin}px;top:${over}px;bottom:${bottom + margin}px;width:${wide}px">${inside}</div>`;
    return `<div class="screen two" style="width:${width}px;height:${height}px">`
      + pane('left', list, `${bar(text('home_title'), 16, ['ic_view_list', 'Settings'])}<div class="apps" style="grid-template-columns:repeat(${across},1fr);gap:${dp(HOME, 'TILE_GAP')}px ${gap}px;padding:${dp(HOME, 'LIST_TOP')}px ${inset}px">${tiles.join('')}</div>${creates ? '' : `<div class="bottom">${button('main', text('action_new_web_app'), {symbol: 'Add'})}</div>`}`)
      + pane('right', page, `${bar(title, side + 4, icons)}<div style="padding:0 ${side}px">${body.join('')}</div><div class="bottom" style="left:${side}px;right:${side}px">${floating}</div>`)
      + '</div>';
  };

  // What an installed app draws with Views (docs/TEMPLATE_SPEC.md T5.8): sizes by the name of their constant.
  const RUNTIME = 'webapp-runtime/src/main/java/com/valghora/shrimpl/runtime/';
  const viewDp = (file, name) => Number(value(`${RUNTIME}${file}.kt`, new RegExp(`const val ${name} = ([\\d.]+)`)));
  const siteText = (name) => value('webapp-runtime/src/main/res/values/strings.xml', new RegExp(`<string name="${name}"[^>]*>([^<]*)</string>`)).replace(/\\(['"@?])/g, '$1');
  /** How an item of a menu looks under the pointer ('hover'), while it is selected ('press'), as the design standard has it, or while its submenu is 'open'. */
  const stated = (state) => (state ? ` data-state="${state}"` : '');
  const COLORS = '.claude/skills/ui-design-standard/references/color.md';
  const [hovered, pressed] = [/`onSurface` at (\d+) % for hover/, /(\d+) % for press/].map((share) => Number(value(COLORS, share)) / 100);
  /** A tile of Quick Settings, as OptionTiles.Tile lays it out. A [wide] one has a row of its own. */
  const tile = (title, symbol, {says = '', on = false, wide = false, end = ''} = {}) =>
    `<div class="tile${on ? ' on' : ''}${wide ? ' wide' : ''}">${icon(symbol)}<div class="grow"><b>${escape(title)}</b>${says ? `<p>${escape(says)}</p>` : ''}</div>${end}</div>`;
  /** What the Zoom tile ends in, at 100 %. */
  const zoom = () => ['site_ic_zoom_out', '', 'site_ic_zoom_in'].map((name) => (name ? `<div class="tonal">${icon(name)}</div>` : '<div class="percent">100%</div>')).join('');
  /** A row of a page behind a tile, as OptionRows.Row. */
  const row = (title, end = '', {symbol, off = false, detail} = {}) => `<div class="view${off ? ' off' : ''}">${symbol ? icon(symbol) : ''}<div class="grow">${escape(title)}${detail ? `<p>${escape(detail)}</p>` : ''}</div>${end}</div>`;
  /** An icon alone, as MenuPageRow.iconButton. */
  const iconButton = (symbol) => `<div class="iconbutton">${icon(symbol)}</div>`;
  /** A line of the Menu page, as MenuRows.Row: its handle, icon and name, then an arrow for a [submenu], and its X; one that [stays] has a lock. A separator has the name null. */
  const menuRow = (name, symbol, {detail, submenu = false, stays = false} = {}) =>
    `<div class="view line">${iconButton('site_ic_drag')}${symbol ? icon(symbol) : ''}<div class="grow">${name === null ? '<hr>' : escape(name)}${detail ? `<p>${escape(detail)}</p>` : ''}</div>${submenu ? icon('site_ic_chevron_right') : ''}${stays ? iconButton('site_ic_lock').replace('class="', 'class="stays ') : iconButton('site_ic_close')}</div>`;
  /** An app's bottom sheet over its page: [body] under [title], with [end] beside that, as AppOptionsPanel. */
  const appSheet = (title, body, {end = '', width = 412, height = 640, tall} = {}) =>
    `<div class="screen" style="width:${width}px;height:${height}px"><div class="scrim"></div><div class="sheet"${tall ? ` style="height:${tall}px"` : ''}><div class="handle"></div><div class="head"><span class="grow">${escape(title)}</span>${end}</div>${body}</div></div>`;

  /** A row of a web app's context menu with the buttons Back, Forward and Reload, or the zoom's; in the menu's grays if [tonal]. */
  const widget = (name, {tonal: gray = false} = {}) => {
    const buttons = {navigation: ['site_ic_back', 'site_ic_forward', 'site_ic_option_pull_to_refresh'], zoom: ['site_ic_menu_zoom_out', '', 'site_ic_option_zoom']}[name];
    return `<div class="widget${gray ? ' plain' : ''}">${buttons.map((b) => (b ? `<i>${icon(b)}</i>` : '<span>100%</span>')).join('')}</div>`;
  };
  /** An app's context menu, as ContextMenuPopup: [items] are a name and its icon each, a submenu's with true after them and then any state, or 'separator', or a `widget`. */
  const contextMenu = (items) => `<div class="menu">${items.map((item) => (item === 'separator' ? '<hr>' : typeof item === 'string' ? item
    : `<div${stated(item[3])}>${icon(item[1])}<span class="grow">${escape(item[0])}</span>${item[2] ? icon('site_ic_chevron_right') : ''}</div>`)).join('')}</div>`;

  const css = `*{box-sizing:border-box;margin:0}svg{display:block;flex:none;fill:currentColor}
.screen{position:relative;overflow:hidden;background:${role('surface')};color:${role('onSurface')};border-radius:12px;font:400 14px/20px Roboto,sans-serif}
.two{background:${role('surfaceContainer')}}.pane{position:absolute;overflow:hidden;background:${role('surface')};border-radius:${corner('Pane')}}.panebar{height:${barHeight}px;display:flex;align-items:center;gap:24px;font-size:32px;line-height:40px}.apps{display:grid}
.apptile{padding:16px 8px;border-radius:${corner('ItemRadius')};display:flex;flex-direction:column;align-items:center;gap:8px;white-space:nowrap}.apptile img{width:${tileIcon}px;height:${tileIcon}px}
.grow{flex:1;min-width:0}.button{display:flex;align-items:center;justify-content:center;gap:8px;flex:none;font-size:14px;line-height:20px;font-weight:500;white-space:nowrap}
.page{position:absolute;left:16px;right:16px}.fade{position:absolute;left:0;right:0;bottom:0}
.bar{position:absolute;inset:0 0 auto;padding:0 24px 0 16px;background:${role('surfaceContainer')};display:flex;align-items:center;gap:20px;font-size:22px;line-height:28px}
.title{display:flex;align-items:center;gap:10px;color:${role('primary')};font-size:16px;line-height:24px;font-weight:500;padding:24px 4px 12px}
.group{display:grid;gap:${dp(settings, 'ITEM_GAP')}px}.item{min-height:72px;padding:14px 20px;display:flex;align-items:center;gap:${dp(settings, 'TEXT_GAP')}px;background:${role('surfaceContainer')};border-radius:${corner('ItemInnerRadius')}}
.item:first-child{border-top-left-radius:${corner('ItemRadius')};border-top-right-radius:${corner('ItemRadius')}}.item:last-child{border-bottom-left-radius:${corner('ItemRadius')};border-bottom-right-radius:${corner('ItemRadius')}}
.off>*{opacity:${value(UI + settings, /DISABLED_ALPHA = ([\d.]+)f/)}}.item b{display:block;font-size:16px;line-height:24px;font-weight:500}.item p{margin-top:2px;color:${role('onSurfaceVariant')}}
.item>svg:first-child{color:${role('primary')}}.option{border-radius:${corner('ItemRadius')}!important;gap:16px}.option svg{color:${role('primary')}}.option+.option{margin-top:${dp(settings, 'OPTION_GAP')}px}
.chosen{background:${role('primaryContainer')}}.chosen,.chosen p,.chosen svg{color:${role('onPrimaryContainer')}!important}.chosen b{font-weight:700}
.field{display:flex;gap:8px;font-size:16px;line-height:24px}.field .grow{height:${dp('common/AppTextField.kt', 'FIELD_HEIGHT')}px;padding:8px 16px;border-radius:999px;background:${role('surfaceContainer')}}.field small{display:block;font-size:12px;line-height:16px;color:${role('onSurfaceVariant')}}.dialogfield{height:${dp('common/AppTextField.kt', 'FIELD_HEIGHT')}px;margin-bottom:24px;padding:8px 16px;border-radius:${corner('Search')};background:${role('surfaceContainerHighest')};display:flex;flex-direction:column;justify-content:center;font-size:16px;line-height:24px}.dialogfield small{font-size:12px;line-height:16px}.dialogfield small,.resting{color:${role('onSurfaceVariant')}}.typing{box-shadow:inset 0 0 0 ${viewDp('DialogField', 'EDGE_DP')}px ${role('primary')}}.typing small{color:${role('primary')}}.typing span::after{content:'';display:inline-block;width:2px;height:20px;margin-left:1px;vertical-align:-4px;background:${role('primary')}}
.empty .grow{display:flex;align-items:center;color:${role('onSurfaceVariant')}}.field.empty .round{background:${role('onSurface')}1a;color:${role('onSurface')}61}
.round{width:${dp('common/AppTextField.kt', 'FIELD_HEIGHT')}px;border-radius:50%;display:grid;place-items:center;background:${tonal.back};color:${tonal.front}}
.step{display:flex;align-items:center;gap:${dp('common/StepLine.kt', 'STEP_GAP')}px;font-size:16px;line-height:24px;margin-top:12px}.step i{width:24px;height:24px;border-radius:50%}
.switch{width:52px;height:32px;flex:none;border-radius:16px;border:2px solid ${role('outline')};background:${role('surfaceContainerHighest')};display:flex;align-items:center;padding:6px}.switch i{width:16px;height:16px;border-radius:8px;background:${role('outline')};display:grid;place-items:center}
.switch.on{border-color:${role('primary')};background:${role('primary')};justify-content:flex-end;padding:2px}.switch.on i{width:24px;height:24px;border-radius:12px;background:${role('onPrimary')};color:${role('primary')}}
.choice{display:flex;gap:4px;align-items:center;font-size:16px;line-height:24px}.bottom{position:absolute;left:16px;right:16px;bottom:16px;display:flex;flex-direction:column;align-items:flex-end;gap:16px}
.card{width:100%;min-height:${dp('common/ToneCard.kt', 'MIN_HEIGHT')}px;padding:4px ${dp('common/ToneCard.kt', 'BUTTONS_END')}px;display:flex;flex-direction:column;justify-content:center}.line{display:flex;align-items:center;gap:${dp('common/ToneCard.kt', 'GAP')}px;padding:4px 0}
.row{display:flex;justify-content:flex-end;gap:8px}.scrim{position:absolute;inset:0;background:#0009}
.dialog{position:absolute;left:${dp(settings, 'DIALOG_MARGIN')}px;right:${dp(settings, 'DIALOG_MARGIN')}px;top:50%;transform:translateY(-50%);padding:24px;border-radius:${corner('Surface')};background:${role('surfaceContainerHigh')}}.dialog h2{font-size:24px;line-height:32px;font-weight:400;margin-bottom:16px}.dialog p{color:${role('onSurfaceVariant')};margin-bottom:20px}.dialog .row{margin-bottom:-4px}.apart{margin:0 auto 0 -12px}
.tiles{display:grid;grid-template-columns:1fr 1fr;gap:${viewDp('OptionTiles', 'GAP_DP')}px}.tile{min-height:${viewDp('OptionTiles', 'HEIGHT_DP')}px;padding:${viewDp('OptionTiles', 'EDGE_DP')}px ${viewDp('OptionTiles', 'SIDE_DP')}px;border-radius:${viewDp('OptionTiles', 'RADIUS_DP')}px;background:${role('surfaceContainerHigh')};display:flex;align-items:center;gap:${viewDp('OptionTiles', 'ICON_GAP_DP')}px}
.tile>svg{color:${role('primary')}}.tile b{display:block;font-weight:500}.tile p{color:${role('onSurfaceVariant')}}.tile.on{background:${role('primaryContainer')}}.tile.on *{color:${role('onPrimaryContainer')}}.tile.on b{font-weight:700}.wide{grid-column:1/-1}.wide b{font-size:16px;line-height:24px}
.tonal{width:40px;height:40px;margin:4px;border-radius:50%;display:grid;place-items:center;background:${tonal.back};color:${tonal.front}}.percent{min-width:64px;text-align:center;font-weight:500;font-size:16px;line-height:24px}.tile:has(.percent){gap:0}.tile:has(.percent)>.grow{margin-left:12px}
.view{min-height:72px;margin-top:${viewDp('OptionRows', 'ITEM_GAP_DP')}px;padding:8px 20px;display:flex;align-items:center;gap:16px;background:${role('surfaceContainerHigh')};border-radius:${viewDp('OptionRows', 'INNER_RADIUS_DP')}px;font-size:16px;line-height:24px;font-weight:500}.view p{font-size:14px;line-height:20px;font-weight:400;color:${role('onSurfaceVariant')}}
.view:first-child{border-top-left-radius:${viewDp('OptionRows', 'OUTER_RADIUS_DP')}px;border-top-right-radius:${viewDp('OptionRows', 'OUTER_RADIUS_DP')}px}.view:last-child{border-bottom-left-radius:${viewDp('OptionRows', 'OUTER_RADIUS_DP')}px;border-bottom-right-radius:${viewDp('OptionRows', 'OUTER_RADIUS_DP')}px}
.view.line{margin-top:${viewDp('OptionRows', 'LIST_GAP_DP')}px;border-radius:${viewDp('OptionRows', 'OUTER_RADIUS_DP')}px;min-height:${viewDp('MenuRows', 'HEIGHT_DP')}px;padding:${viewDp('MenuRows', 'EDGE_DP')}px 8px ${viewDp('MenuRows', 'EDGE_DP')}px 0;gap:0}.line>svg{margin-right:${viewDp('MenuRows', 'ICON_GAP_DP')}px}.line>.grow~svg{margin-right:0}.line hr{height:1px;border:0;margin:0;width:${viewDp('MenuRows', 'SEPARATOR_DP')}px;background:${role('outline')}}.stays{color:${role('onSurfaceVariant')}}.iconbutton{width:40px;height:40px;margin:4px;border-radius:50%;display:grid;place-items:center;flex:none}
[data-state]{position:relative}[data-state]::after{content:"";position:absolute;inset:0;border-radius:inherit;background:currentColor;opacity:${hovered}}[data-state=press]::after{opacity:${pressed}}[data-state=open]::after{opacity:0}.menu [data-state]{background:${role('secondaryContainer')};color:${role('onSecondaryContainer')};margin:0 ${viewDp('ContextMenuPopup', 'ITEM_INSET_DP')}px;padding:0 ${viewDp('ContextMenuPopup', 'SIDE_DP') - viewDp('ContextMenuPopup', 'ITEM_INSET_DP')}px;border-radius:${viewDp('ContextMenuPopup', 'ITEM_CORNER_DP')}px}
.menu{display:inline-block;font-size:14px;line-height:20px;min-width:${viewDp('ContextMenuPopup', 'MIN_WIDTH_DP')}px;max-width:${viewDp('ContextMenuPopup', 'MAX_WIDTH_DP')}px;padding:${viewDp('ContextMenuPopup', 'END_DP')}px 0;border-radius:${viewDp('ContextMenuPopup', 'CORNER_DP')}px;background:${role('surfaceContainer')};box-shadow:0 2px 6px #0008}.menu div{min-height:${viewDp('ContextMenuPopup', 'ITEM_HEIGHT_DP')}px;padding:0 ${viewDp('ContextMenuPopup', 'SIDE_DP')}px;display:flex;align-items:center;gap:${viewDp('ContextMenuPopup', 'ICON_GAP_DP')}px;font-weight:500}.menu svg{color:${role('primary')}}.menu [data-state] svg{color:inherit}.menu hr{height:1px;border:0;margin:${viewDp('ContextMenuPopup', 'EDGE_DP')}px ${viewDp('ContextMenuPopup', 'SEPARATOR_INSET_DP')}px;background:${role('outlineVariant')}}
.menu .widget{padding:0 ${viewDp('ContextMenuPopup', 'EDGE_DP') + 4}px;gap:8px}.widget>*{flex:1;min-width:${viewDp('ContextMenuPopup', 'WIDGET_PART_DP') - 8}px;height:40px;border-radius:20px;display:grid;place-items:center}.widget i{background:${role('primaryContainer')}}.menu .widget i svg{color:${role('onPrimaryContainer')}}.plain i{background:${role('surfaceContainerHighest')}}.menu .plain i svg{color:${role('onSurface')}}
.sheet{position:absolute;left:0;right:0;bottom:0;padding:0 ${viewDp('AppOptionsPanel', 'SIDE_DP')}px ${viewDp('AppOptionsPanel', 'SHEET_BOTTOM_DP')}px;border-radius:28px 28px 0 0;background:${role('surfaceContainer')}}.handle{width:32px;height:4px;border-radius:2px;margin:${viewDp('AppOptionsPanel', 'HANDLE_ROOM_DP')}px auto;background:${role('onSurfaceVariant')}}.head{min-height:${viewDp('AppOptionsPanel', 'TITLE_HEIGHT_DP')}px;padding-left:${viewDp('AppOptionsPanel', 'TITLE_SIDE_DP') - viewDp('AppOptionsPanel', 'SIDE_DP')}px;margin-bottom:${viewDp('AppOptionsPanel', 'TITLE_BOTTOM_DP')}px;display:flex;align-items:center;font-size:22px;line-height:28px}`;
  const drawn = {button, item, section, toggle, choice, optionCard, field, dialogField, step, message, dialog, editDialog, screen, appTile, twoPanes, tile, zoom, row, iconButton, menuRow, appSheet, contextMenu, widget};
  // What a part is given may hold other parts, never one drawn by hand; then what it made is known as a part's.
  const checked = Object.fromEntries(Object.entries(drawn).map(([name, part]) => [name, (...given) => {
    noneByHand(given);
    return part(...given).replaceAll(BY_HAND, `class="${OWN} $1`);
  }]));
  return {css, role, text, icon, siteText, ...checked};
}

/** Writes [frames], each a caption and a screen, side by side as `<file>.jpg`, small enough to be looked at anywhere. */
export async function picture(file, frames, {light = false} = {}) {
  noneByHand(frames);
  const {chromium} = createRequire(import.meta.url)('playwright');
  const fonts = process.env.MOCKUP_FONTS;
  if (!fonts) console.error('mockup: MOCKUP_FONTS is not set, so the text is not in Roboto');
  const faces = fonts ? [['Regular', 400], ['Medium', 500], ['Bold', 700]].map(([name, weight]) => `@font-face{font-family:Roboto;font-weight:${weight};src:url(data:font/ttf;base64,${fs.readFileSync(path.join(fonts, `Roboto-${name}.ttf`)).toString('base64')})}`).join('') : '';
  const html = `<!doctype html><meta charset="utf-8"><style>${faces}${parts({light}).css}body{background:#3C4043;padding:32px;width:max-content}.frames{display:flex;gap:40px}h1{color:#fff;font:500 20px/28px Roboto,sans-serif;height:40px}</style><div class="frames">${frames.map(([caption, screen]) => `<div><h1>${escape(caption)}</h1>${screen}</div>`).join('')}</div>`;
  const browser = await chromium.launch();
  try {
    const page = await browser.newPage({viewport: {width: 100, height: 100}});
    await page.setContent(html);
    const {width} = await page.locator('body').boundingBox();
    const sharp = await browser.newPage({viewport: {width: Math.ceil(width), height: 100}, deviceScaleFactor: Math.min(2, 1700 / width)});
    await sharp.setContent(html);
    await sharp.evaluate(() => document.fonts.ready);
    await sharp.locator('body').screenshot({path: `${file}.jpg`, type: 'jpeg', quality: 82});
  } finally {
    await browser.close();
  }
}

/** Every part once. */
function all(p) {
  return p.screen('Settings', [
    p.section(p.text('settings_about'), 'ic_section_about', [
      p.item('status', {summary: p.text('update_not_checked'), end: p.button('status', p.text('action_check'))}),
      ...['SUCCESS', 'ERROR', 'UPDATE', 'CAUTION'].map((tone) => p.item('status', {summary: tone, tone, end: p.button('status', p.text('action_check'), {tone})})),
      p.item('switch', {end: p.toggle(true)}), p.item('switch', {end: p.toggle(false)}), p.item('choice', {end: p.choice('Disabled')}), p.item('off', {off: true}),
    ]),
    `<div class="row" style="padding:16px 0">${p.button('text', 'text')}${p.button('filled', 'filled')}</div><div class="row">${p.button('side', 'side')}${p.button('action', 'action', {symbol: 'Check'})}${p.button('second', 'second', {symbol: 'Check'})}${p.button('main', 'main', {symbol: 'Check'})}</div>`,
    p.optionCard(p.text('open_as_native'), p.text('open_as_native_detail'), 'ic_section_install', true), p.optionCard(p.text('open_as_web'), p.text('open_as_web_detail'), 'ic_section_window', false),
    `<div style="height:16px"></div>${p.field(p.text('field_website'), 'example.com', 'Search')}`, ...['DONE', 'CURRENT', 'FAILED', 'WAITING'].map((state) => p.step(state, state)),
    ...['SUCCESS', 'ERROR', 'UPDATE', 'CAUTION', 'INFO'].map((tone) => `<div style="margin-top:8px">${p.message(tone, tone, tone === 'ERROR' ? [p.text('action_dismiss')] : [])}</div>`),
    `<div style="height:16px"></div><div class="tiles">${p.tile(p.siteText('site_option_zoom'), 'site_ic_option_zoom', {wide: true, end: p.zoom()})}${p.tile('on', 'site_ic_option_dark_mode', {says: 'On', on: true})}${p.tile('off', 'site_ic_option_dark_mode', {says: 'Off'})}</div><div style="margin-top:16px">${p.row('row', p.toggle(true))}${p.row('row')}</div><div style="margin-top:16px">${p.menuRow('line', 'site_ic_menu_print')}${p.menuRow('submenu', 'site_ic_menu_submenu', {submenu: true})}</div><div style="margin-top:16px">${p.contextMenu([p.widget('navigation'), p.widget('zoom', {tonal: true}), ['submenu', 'site_ic_menu_submenu', true], 'separator', ['item', 'site_ic_menu_app_options']])}</div>`,
  ], {height: 2500});
}

if (process.argv[1] && import.meta.url === pathToFileURL(fs.realpathSync(process.argv[1])).href) {
  const [option] = process.argv.slice(2);
  if (!option) {
    console.error(`usage: ${path.relative(process.cwd(), fileURLToPath(import.meta.url))} --check | <file without .jpg>`);
    process.exit(2);
  }
  const both = [['Dark', parts()], ['Light', parts({light: true})]];
  const edit = both.map(([, p]) => ['', 'Tools'].map((value) => ['Dialog that edits', p.screen('Menu', [], {height: 320, dialog: p.editDialog(p.siteText('site_menu_new_submenu'), value, {typing: Boolean(value)})})]));
  const dialog = both.map(([name, p]) => [name, p.screen('Settings', [], {dialog: p.dialog(p.text('update_allow_title'), p.text('update_allow_text'), [p.text('action_disallow'), p.text('action_allow')], {cancel: p.text('action_cancel')})})]);
  if (option === '--check') {
    both.forEach(([, p]) => { all(p); p.twoPanes([p.appTile('App', '')], p.text('create_title'), []); });
    console.log('mockup: every part has its values in the code');
  } else {
    for (const light of [false, true]) await picture(`${option}-${light ? 'light' : 'dark'}`, [['Parts', all(parts({light}))], ['Dialog', dialog[Number(light)][1]], ...edit[Number(light)]], {light});
  }
}
