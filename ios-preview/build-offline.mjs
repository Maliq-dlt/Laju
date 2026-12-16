// Build a single-file Safari preview from the audited local assets.
// This tool is intentionally dependency-free and never contacts a remote host.
import { readFileSync, writeFileSync } from 'node:fs'
import { resolve } from 'node:path'
import { fileURLToPath } from 'node:url'

const root = resolve(fileURLToPath(new URL('.', import.meta.url)))
const web = resolve(root, 'web')
const output = resolve(root, 'Strive-Offline.html')
const text = name => readFileSync(resolve(web, name), 'utf8')
const dataUrl = (name, type) =>
  `data:${type};base64,${readFileSync(resolve(web, 'assets', name)).toString('base64')}`
const textDataUrl = name =>
  `data:text/plain;charset=utf-8,${encodeURIComponent(text('assets/' + name))}`

const css = text('app.css')
  .replaceAll('url(assets/manrope.ttf)', `url(${dataUrl('manrope.ttf', 'font/ttf')})`)
  .replaceAll('url(assets/inter.ttf)', `url(${dataUrl('inter.ttf', 'font/ttf')})`)
const html = text('index.html')
  .replace(/<link rel="preload"[^>]+>/, '')
  .replace('<link rel="stylesheet" href="app.css">', `<style>${css}</style>`)
  .replace('<script defer src="assets/icons.js"></script>', `<script>${text('assets/icons.js')}</script>`)
  .replace('<script defer src="demo-auth.js"></script>', `<script>${text('demo-auth.js')}</script>`)
  .replace('<script defer src="app.js"></script>', `<script>${text('app.js')}</script>`)
  .replaceAll('assets/innova.webp', dataUrl('innova.webp', 'image/webp'))
  .replaceAll('assets/nmax.webp', dataUrl('nmax.webp', 'image/webp'))
  .replaceAll('assets/Vehicles.txt', textDataUrl('Vehicles.txt'))
  .replaceAll('assets/Phosphor-MIT.txt', textDataUrl('Phosphor-MIT.txt'))
  .replaceAll('assets/inter-OFL.txt', textDataUrl('inter-OFL.txt'))
  .replaceAll('assets/manrope-OFL.txt', textDataUrl('manrope-OFL.txt'))
if (html.indexOf('id="phone"') < 0 || html.indexOf('const phone =') < html.indexOf('id="phone"'))
  throw Error('Markup Strive harus tersedia sebelum skrip aplikasi dijalankan.')
writeFileSync(output, `<!-- Generated locally by build-offline.mjs. Do not edit by hand. -->\n${html}`)
console.log(output)
