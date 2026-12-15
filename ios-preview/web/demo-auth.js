'use strict'
// Volatile UI fixtures only. No links to real Google, Supabase or device data.
function previewAccounts() {
  const accounts = new Map()
  const googleUsers = [
    {name:'Nadia Putri',email:'nadia@example.invalid'},
    {name:'Bima Arya',email:'bima@example.invalid'}
  ]
  const key = email => email.trim().toLowerCase()
  function create(name,email,method) {
    return {name,email,method,schedule:[null,null],vehicle:0}
  }
  function register(name,email,password,again) {
    email=key(email)
    if(!name.trim() || name.trim().length>48 || !/^[^\s@]+@[^\s@]+\.[^\s@]+$/.test(email) || email.length>254)
      return 'Periksa nama dan alamat email.'
    if(password.length<8 || !password.trim()) return 'Gunakan minimal 8 karakter untuk kata sandi contoh.'
    if(password!==again) return 'Konfirmasi kata sandi belum cocok.'
    if(accounts.has(email) || googleUsers.some(u=>u.email===email)) return 'Email contoh sudah dipakai. Pilih Masuk atau gunakan email lain.'
    const user=create(name.trim(),email,'Email')
    accounts.set(email,{user,match:value=>value===password})
    return null
  }
  function login(email,password) {
    const row=accounts.get(key(email))
    return row?.match?.(password) ? row.user : null
  }
  function google(i,register=false) {
    const profile=googleUsers[i]
    if(!profile) return null
    if(register && !accounts.has(profile.email))
      accounts.set(profile.email,{user:create(profile.name,profile.email,'Google')})
    const user=accounts.get(profile.email)?.user
    return user?.method==='Google' ? user : null
  }
  register('Aditya Saputra','aditya@example.invalid','Strive123','Strive123')
  google(0,true)
  return {register,login,google,googleUsers}
}
if(typeof module!=='undefined') module.exports=previewAccounts
