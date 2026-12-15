const test=require('node:test')
const assert=require('node:assert/strict')
const fixtures=require('./web/demo-auth.js')
test('Login tidak mendaftarkan email secara otomatis',()=>{
  const f=fixtures()
  const mail='user@example.invalid'
  const pw='Demo1234'
  assert.equal(f.login(mail,pw),null)
  assert.ok(f.register('Rini',mail,pw,'beda'))
  assert.ok(f.register('Rini',mail,'a','a'))
  assert.equal(f.login(mail,pw),null)
  assert.equal(f.register('Rini',mail,pw,pw),null)
  assert.equal(f.login(mail,'salah'),null)
  assert.equal(f.login(' USER@EXAMPLE.INVALID ',pw).name,'Rini')
  assert.ok(f.register('Budi',mail,'Testing1','Testing1'))
  assert.equal(f.login(mail,'Testing1'),null)
  assert.equal(fixtures().login(mail,pw),null)
})
test('Identitas Google yang baru harus didaftarkan dulu',()=>{
  const f=fixtures()
  assert.equal(f.google(0).method,'Google')
  assert.equal(f.google(1),null)
  assert.equal(f.google(9,true),null)
  assert.equal(f.google(1,true).method,'Google')
  assert.equal(f.google(1).name,'Bima Arya')
  assert.equal(f.login(f.google(1).email,''),null)
  assert.ok(f.register('Rini',f.google(0).email,'contoh123','contoh123'))
})
test('Data garasi contoh terpisah untuk setiap profil',()=>{
  const f=fixtures()
  f.google(0).schedule[1]=1000
  f.google(0).vehicle=1
  assert.deepEqual(f.login('aditya@example.invalid','Strive123').schedule,[null,null])
  assert.equal(f.google(1,true).vehicle,0)
  assert.equal(f.google(0).schedule[1],1000)
})
