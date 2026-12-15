// Static preview only. Keep one copy of the audited Android assets in source control.
import { mkdirSync, readFileSync, copyFileSync, writeFileSync } from 'node:fs'
const root = new URL('../android/app/src/debug/', import.meta.url)
const target = new URL('web/assets/', import.meta.url)
mkdirSync(target, {recursive: true})
for (const file of ['res/drawable-nodpi/innova.webp', 'res/drawable-nodpi/nmax.webp',
    'res/font/inter.ttf', 'res/font/manrope.ttf', 'assets/licenses/Vehicles.txt',
    'assets/licenses/Phosphor-MIT.txt', 'assets/licenses/inter-OFL.txt', 'assets/licenses/manrope-OFL.txt']) {
  copyFileSync(new URL(file, root), new URL(file.split('/').pop(), target))
}
const icons = {}
for (const name of ['strive_logo','play_fill','bell','device_mobile','car','motorcycle','house',
  'clock_counter_clockwise','gear_six','gauge','caret_left','caret_right','wrench','path','timer',
  'check_circle','arrow_counter_clockwise','calendar_blank','info','x','stop_fill']) {
  const file = name === 'strive_logo' ? name : 'ic_' + name
  const xml = readFileSync(new URL('res/drawable/' + file + '.xml', root), 'utf8')
  const dimension = key => xml.match(new RegExp('android:viewport' + key + '="([0-9]+)"'))[1]
  const paths = [...xml.matchAll(/android:pathData="([Mm0-9A-Za-z., -]+)"/g)]
  if (paths.length !== 1) throw Error('Periksa vektor ' + name)
  icons[name] = '<svg aria-hidden="true" viewBox="0 0 ' + dimension('Width') + ' ' + dimension('Height') +
      '"><path fill="currentColor" d="' + paths[0][1] + '"/></svg>'
}
writeFileSync(new URL('icons.js', target), 'const icons = ' + JSON.stringify(icons) + '\n')
