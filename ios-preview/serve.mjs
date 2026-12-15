// Temporary static file preview for one private Windows Wi-Fi network.
import { createServer } from 'node:http'
import { readFileSync } from 'node:fs'
import { execFileSync } from 'node:child_process'
import { randomBytes } from 'node:crypto'
import { isIPv4 } from 'node:net'
function wifi() {
  const command = `$ErrorActionPreference='Stop'
    $profile = Get-NetConnectionProfile -InterfaceAlias 'Wi-Fi'
    if($profile.NetworkCategory -ne 'Private'){exit 1}
    Get-NetIPAddress -InterfaceIndex $profile.InterfaceIndex -AddressFamily IPv4 |
      Where-Object { $_.PrefixLength -eq 24 -and $_.AddressState -eq 'Preferred' } |
      Select-Object -First 1 -ExpandProperty IPAddress`
  const ip = execFileSync('powershell.exe',['-NoProfile','-Command',command],
    {encoding:'utf8',windowsHide:true,timeout:10000}).trim()
  if (!isIPv4(ip) || !/^(192\.168\.|10\.|172\.(1[6-9]|2\d|3[01])\.)/.test(ip))
    throw Error('Gunakan Wi-Fi privat dengan IPv4 /24.')
  return ip
}
const ip = wifi()
const prefix = ip.slice(0,ip.lastIndexOf('.')+1)
const port = 8787
const resume = process.env.STRIVE_PREVIEW_PATH
const route = /^\/strive-[0-9a-f]{18}\/$/.test(resume) ? resume : '/strive-' + randomBytes(9).toString('hex') + '/'
const mime = {js:'text/javascript',css:'text/css',html:'text/html',ttf:'font/ttf',webp:'image/webp',txt:'text/plain; charset=utf-8'}
const files = new Map()
for (const name of ['index.html','demo-auth.js','app.js','app.css','assets/innova.webp','assets/nmax.webp',
  'assets/icons.js','assets/manrope.ttf','assets/inter.ttf','assets/Vehicles.txt',
  'assets/inter-OFL.txt','assets/manrope-OFL.txt','assets/Phosphor-MIT.txt']) {
  files.set(route + (name==='index.html'?'':name), {
    data: readFileSync(new URL('web/'+name,import.meta.url)), type:mime[name.split('.').pop()]
  })
}
const server = createServer((req,res) => {
  const file = files.get(req.url)
  if (!req.socket.remoteAddress?.startsWith(prefix) || req.headers.host !== ip+':'+port ||
    !['GET','HEAD'].includes(req.method) || !file) {
    res.writeHead(404).end()
    return
  }
  res.writeHead(200,{'Content-Type':file.type,'Cache-Control':'no-store','Referrer-Policy':'no-referrer',
    'X-Content-Type-Options':'nosniff','Permissions-Policy':'geolocation=(), camera=(), microphone=()',
    'Content-Security-Policy':"default-src 'self'; connect-src 'none'; frame-ancestors 'none'; base-uri 'none'; form-action 'none'; object-src 'none'"})
  res.end(req.method==='HEAD'?undefined:file.data)
})
server.listen(port,ip,()=>{
  console.log('http://'+ip+':'+port+route)
  console.log('Strive aktif selama 2 jam. Tekan Ctrl+C untuk berhenti.')
})
function stop() { server.close(); server.closeAllConnections() }
setTimeout(stop,7200000).unref()
setInterval(()=>{ try { if(wifi()!==ip) stop() } catch { stop() } },60000).unref()
