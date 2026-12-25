// The fallback palette of the design standard from one seed color: Material's tonal spot scheme, light and dark.
//
//   mkdir palette && cd palette && npm init -y && npm install @material/material-color-utilities@0.3.0
//   cp <this file> . && node palette.mjs '#2E7FB8'             the hex value of every role, as JSON
//   node palette.mjs '#2E7FB8' compose                         the two palettes of assets/compose/DesignTheme.kt
//   node palette.mjs '#2E7FB8' views                           the colors of assets/views/values and values-night
//
// Version 0.3.0 of the package, because later ones need a bundler to run in Node.
import {Hct, MaterialDynamicColors, SchemeTonalSpot, argbFromHex, hexFromArgb} from '@material/material-color-utilities';

const ROLES = [
  'primary', 'onPrimary', 'primaryContainer', 'onPrimaryContainer', 'inversePrimary',
  'secondary', 'onSecondary', 'secondaryContainer', 'onSecondaryContainer',
  'tertiary', 'onTertiary', 'tertiaryContainer', 'onTertiaryContainer',
  'background', 'onBackground', 'surface', 'onSurface', 'surfaceVariant', 'onSurfaceVariant',
  'inverseSurface', 'inverseOnSurface', 'error', 'onError', 'errorContainer', 'onErrorContainer',
  'outline', 'outlineVariant', 'scrim', 'surfaceBright', 'surfaceDim', 'surfaceContainer', 'surfaceContainerHigh',
  'surfaceContainerHighest', 'surfaceContainerLow', 'surfaceContainerLowest',
];

const [seed = '#2E7FB8', format = 'json'] = process.argv.slice(2);
if (!/^#[0-9a-fA-F]{6}$/.test(seed) || !['json', 'compose', 'views'].includes(format)) {
  console.error("usage: node palette.mjs '#RRGGBB' [json|compose|views]");
  process.exit(2);
}

const palette = {};
for (const theme of ['light', 'dark']) {
  const scheme = new SchemeTonalSpot(Hct.fromInt(argbFromHex(seed)), theme === 'dark', 0);
  const hex = (role) => hexFromArgb(MaterialDynamicColors[role].getArgb(scheme)).toUpperCase();
  palette[theme] = Object.fromEntries(ROLES.map((role) => [role, hex(role)]));
}

if (format === 'json') {
  console.log(JSON.stringify(palette, null, 2));
} else if (format === 'compose') {
  for (const [theme, build, name] of [['light', 'lightColorScheme', 'LightPalette'], ['dark', 'darkColorScheme', 'DarkPalette']]) {
    const lines = ROLES.map((role) => `    ${role} = Color(0xFF${palette[theme][role].slice(1)}),`);
    lines.push(`    surfaceTint = Color(0xFF${palette[theme].primary.slice(1)}),`);
    console.log(`private val ${name} = ${build}(\n${lines.join('\n')}\n)\n`);
  }
} else {
  const snake = (role) => role.replace(/[A-Z]/g, (letter) => '_' + letter.toLowerCase());
  for (const [theme, folder] of [['light', 'values'], ['dark', 'values-night']]) {
    console.log(`<!-- ${folder}/design_colors.xml -->`);
    for (const role of ROLES) {
      if (!['scrim', 'background', 'onBackground'].includes(role)) console.log(`    <color name="design_${snake(role)}">${palette[theme][role]}</color>`);
    }
  }
}
