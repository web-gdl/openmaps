// Convierte los SVG generados por render.py en PNG con resvg y la fuente Roboto.
// Uso: node render.js <carpeta de fuentes .ttf> <archivo.svg>...
const { Resvg } = require('@resvg/resvg-js');
const fs = require('fs');
const path = require('path');
const [fontDir, ...files] = process.argv.slice(2);
const fonts = fs.readdirSync(fontDir).filter(f => f.endsWith('.ttf')).map(f => path.join(fontDir, f));
for (const f of files) {
  const r = new Resvg(fs.readFileSync(f, 'utf8'), {
    font: { fontFiles: fonts, loadSystemFonts: false, defaultFontFamily: 'Roboto' },
    shapeRendering: 2, textRendering: 2,
  });
  fs.writeFileSync(f.replace(/\.svg$/, '.png'), r.render().asPng());
  console.log(path.basename(f).replace(/\.svg$/, '.png'));
}
