const {chromium}=require('playwright-core')
const {spawn}=require('node:child_process'), assert=require('node:assert/strict')
// Run from the workspace with playwright-core and Chrome installed.
const fs=require('node:fs')
const path=require('node:path')
const out=path.resolve(process.env.ASOF_PREVIEWS||'dist')
fs.mkdirSync(out,{recursive:true})
const landing='http://127.0.0.1:4173'
const web=spawn(process.execPath,['dev.mjs'],{cwd:__dirname,env:{PATH:process.env.PATH},stdio:'inherit'})
async function run(){
 let browser
 try {
  browser=await chromium.launch({channel:'chrome',headless:true})
  for(const url of [landing, landing+'/demo']){
   for(let wait=0;wait<40;wait++){
    try { if((await fetch(url)).ok)break } catch {}
    await new Promise(resolve=>setTimeout(resolve,100))
   }
  }
  const page=await browser.newPage({reducedMotion:'reduce'})
  page.setDefaultTimeout(3500)
  const errors=[]
  page.on('pageerror',e=>errors.push(e.message))
  for(const width of [320,360,390,768,1024,1440]){
   await page.setViewportSize({width,height:width===1440?940:844})
   await page.goto(landing+'/#waitlist')
   const position=await page.locator('#waitlist').boundingBox()
   assert.ok(position.y>=0 && position.y+position.height<=844,'Waitlist above the fold at '+width)
   assert.ok((await page.locator('.copy p').boundingBox()).y>=0,'Context visible at '+width)
   assert.match(await page.title(),/^AsOf — See your last saved bank balance offline/)
   assert.ok(await page.evaluate(()=>document.documentElement.scrollWidth<=innerWidth && [...document.images].every(el=>el.complete && el.naturalWidth>0 && el.alt==='AsOf')))
   const bounds=await page.evaluate(async()=>{
    const temp=document.createElement('div')
    temp.innerHTML=await (await fetch('brand/asof.svg')).text()
    document.body.append(temp)
    const svg=temp.querySelector('svg'), r=svg.getBBox(),v=svg.viewBox.baseVal
    const inside=r.x>=0 && r.y>=0 && r.x+r.width<=v.width && r.y+r.height<=v.height
    temp.remove()
    return inside
   })
   assert.ok(bounds)
   if([1440,390].includes(width))await page.screenshot({path:out+'/asof-'+(width===1440?'desktop':'mobile')+'.png',fullPage:width===390})
   if(width<=760){
    await page.click('.toggle')
    assert.equal(await page.getAttribute('.toggle','aria-expanded'),'true')
    await page.keyboard.press('Escape')
    assert.equal(await page.getAttribute('.toggle','aria-expanded'),'false')
   }
   assert.doesNotMatch(await page.content(), /pilot/i)
   await page.click('header [data-join]')
   assert.ok(await page.locator('#waitlist input[type=email]').evaluate(el=>el===document.activeElement))
   assert.equal(await page.textContent('#waitlist button span'),'Save my spot')
   assert.equal(await page.getAttribute('.recent a','href'),'/demo#history')
   await page.click('#visibility')
   assert.equal(await page.getAttribute('#visibility','aria-label'),'Show balances')
   await page.click('#visibility')
   for (const d of [7,14,30]){
    await page.click('[data-days="'+d+'"]')
    assert.equal(await page.textContent('#period'),'in '+d+' days')
   }
   assert.equal(await page.getAttribute('a.learn','href'),'/demo')
   const long='alexandra.wisniewska-kowalczyk+signup@northwind-industries.example.com'
   await page.fill('#waitlist input[type=email]',long)
   let attempt=0
   const spot=width===320?9999999:width===360?1:width===768?12345:42
   await page.route('**/api/waitlist',route=>route.fulfill({status:[400,503,200][attempt++],json:{ok:attempt===3,position:spot}}))
   for(const message of ['Check your email','couldn’t save','on the waitlist']){
    await page.click('#waitlist button')
    await page.waitForFunction(m=>document.querySelector('#waitlist-status').textContent.includes(m),message)
    assert.ok(await page.evaluate(()=>document.documentElement.scrollWidth<=innerWidth))
   }
   assert.equal(await page.textContent('#waitlist-status strong'),'You’re #'+spot.toLocaleString('en-GB')+' on the waitlist.')
   assert.match(await page.textContent('#waitlist-status'), /One less number to remember/)
   assert.equal(await page.textContent('header [data-join]'),'Spot saved')
   assert.ok(await page.isHidden('#waitlist input[type=email]'))
   assert.ok(await page.locator('#waitlist-status').evaluate(el=>el===document.activeElement && el.scrollWidth<=el.clientWidth))
   if([320,390,1440].includes(width))await page.screenshot({path:out+'/asof-waitlist-'+width+'.png'})
   await page.click('header [data-join]')
   assert.ok(await page.locator('#waitlist-status').evaluate(el=>el===document.activeElement))
   await page.click('a[href="#waitlist-privacy"]')
   await page.waitForSelector('#waitlist-privacy[open]')
   const kit=await page.goto(landing+'/brand')
   assert.equal(kit.status(),200)
   assert.ok(await page.evaluate(()=>document.documentElement.scrollWidth<=innerWidth && [...document.images].every(el=>el.complete && el.naturalWidth>0)),'brand at '+width)
   const paper=await page.goto(landing+'/whitepaper')
   assert.equal(paper.status(),200)
   assert.ok(await page.evaluate(()=>document.documentElement.scrollWidth<=innerWidth),'whitepaper at '+width)
   assert.ok(await page.isVisible('.contents a[href="#limits"]'))
   if([1440,390].includes(width))await page.screenshot({path:out+'/asof-whitepaper-'+width+'.png',fullPage:true})
   await page.click('.paper .pill')
   await page.waitForURL(landing+'/demo#seal')
   await page.waitForSelector('#print code:not(:empty)',{state:'attached'})
   await page.goto(landing+'/#privacy')
   await page.waitForSelector('details#privacy[open]')
   await page.click('a.learn')
   await page.waitForURL(landing+'/demo')
   await page.click('.join-asof')
   await page.waitForURL(landing+'/#waitlist')
   await page.click('.recent a')
   await page.waitForURL(landing+'/demo#history')
   await page.waitForSelector('#rows tr:nth-child(30)')
   for(const path of ['/demo','/privacy','/terms','/checks']){
    const response=await page.goto(landing+path)
    assert.equal(response.headers()['x-robots-tag'],'noindex, nofollow')
    assert.ok((await page.title()).includes('AsOf'))
    assert.doesNotMatch(await page.content(), /pilot/i)
    assert.ok(await page.evaluate(()=>document.documentElement.scrollWidth<=innerWidth),path+' at '+width)
    assert.ok((await page.locator('.brand svg').boundingBox()).width>=64)
    if(path==='/checks'){
     await page.route('**/checks/simplefin',route=>route.fulfill({json:{minor:1203,currency:'USD'}}))
     await page.click('[data-id=simplefin] button')
     await page.waitForSelector('[data-id=simplefin][data-status=passed]')
     assert.match(await page.textContent('#check-summary'),/1 of 1 checks passed/)
     if(width===390)await page.screenshot({path:out+'/asof-checks.png',fullPage:true})
     await page.click('#clear')
     assert.equal(await page.isDisabled('#download'),true)
    }
   }
   console.log(width,'OK')
  }
  assert.deepEqual(errors,[])
 }finally{await browser?.close();web.kill()}
}
run().catch(e=>{console.error(e); process.exitCode=1})
