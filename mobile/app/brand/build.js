// The OnyxFit logo, drawn as geometry, and every image made from it.
// Run: node brand/build.js   (needs Playwright's Chromium)
const fs = require('fs');
const path = require('path');
const { chromium } = require('playwright');

const X_AND_F =
  'M1476 670H1567L1617.5 746L1669 670H1759L1666 808L1691 846C1700 770 1760 727 1855 727H2027V804H1877V958H1798V813C1765 833 1750 865 1750 898C1750 920 1755 940 1763 958H1674L1617.5 873L1561 958H1471L1569 808Z' +
  'M1797 558H2033V634H1877V708C1850 708 1822 711 1797 716Z';
const WORD =
  // O
  'M447 757A203 207 0 1 1 853 757A203 207 0 1 1 447 757ZM527 757.5A123 129.5 0 1 0 773 757.5A123 129.5 0 1 0 527 757.5Z' +
  // n
  'M893 670H967V703C985 677 1015 663 1050 663C1118 663 1160 706 1160 788V958H1084V800C1084 757 1064 733 1027 733C990 733 967 757 967 803V958H893Z' +
  // y
  'M1175 670H1259L1327 855L1389 670H1471L1364 973C1339 1045 1312 1073 1250 1073H1213V1005H1222C1262 1005 1280 988 1286 952V946Z' +
  X_AND_F +
  // i, t
  'M2070 591.5A46.5 46.5 0 1 1 2163 591.5A46.5 46.5 0 1 1 2070 591.5ZM2080 670H2155V958H2080Z' +
  'M2235 611L2311 587V670H2372V744H2311V855C2311 880 2325 890 2350 890C2360 890 2369 889 2376 887V957C2366 959 2350 960 2338 960C2272 960 2235 925 2235 860V744H2188V670H2235Z';

const wordmark = (color) => `<svg xmlns="http://www.w3.org/2000/svg" viewBox="445 543 1933 532" role="img" aria-label="OnyxFit"><path fill="${color}" d="${WORD}"/></svg>`;
const mark = (color) => `<svg xmlns="http://www.w3.org/2000/svg" viewBox="1471 558 562 400" role="img" aria-label="OnyxFit"><path fill="${color}" d="${X_AND_F}"/></svg>`;

const root = path.join(__dirname, '..');
const at = (p) => path.join(root, p);

(async () => {
  fs.writeFileSync(at('src/assets/img/onyxfit-logo.svg'), wordmark('#000'));
  fs.writeFileSync(at('src/assets/img/onyxfit-mark.svg'), mark('#000'));
  const browser = await chromium.launch();
  const page = await browser.newPage();
  const shot = async (file, size, body, background) => {
    await page.setViewportSize({ width: size, height: size });
    await page.setContent(`<body style="margin:0;background:${background};display:grid;place-items:center;height:100vh"><style>svg{display:block}</style>${body}</body>`);
    await page.screenshot({ path: at(file), omitBackground: false });
  };
  const sized = (svg, width) => svg.replace('<svg ', `<svg style="width:${width}px" `);
  // Square and full bleed: iOS and Android cut the corners themselves
  const icon = (file, size, share = 0.64) => shot(file, size, sized(mark('#fff'), size * share), '#000');
  await icon('ios/App/App/Assets.xcassets/AppIcon.appiconset/AppIcon-512@2x.png', 1024);
  await icon('src/assets/icons/icon-512x512.png', 512, 0.58);
  await icon('src/assets/icons/icon-192x192.png', 192, 0.58);
  await icon('src/assets/icons/apple-touch-icon.png', 180);
  await icon('src/assets/icon/favicon.png', 64, 0.78);
  // Android before 8, which has no adaptive icons; newer ones use res/drawable/ic_launcher_foreground.xml
  for (const [dpi, size] of Object.entries({ mdpi: 48, hdpi: 72, xhdpi: 96, xxhdpi: 144, xxxhdpi: 192 })) {
    for (const n of ['', '_round']) await icon(`android/app/src/main/res/mipmap-${dpi}/ic_launcher${n}.png`, size);
  }
  for (const n of ['', '-1', '-2']) {
    await shot(`ios/App/App/Assets.xcassets/Splash.imageset/splash-2732x2732${n}.png`, 2732, sized(wordmark('#000'), 1000), '#fff');
  }
  await browser.close();
})();
