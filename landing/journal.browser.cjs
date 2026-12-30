const {chromium}=require('playwright-core')
const {spawn,spawnSync}=require('node:child_process'), assert=require('node:assert/strict')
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
   const latest=await page.textContent('dl dt')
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
   const paper=await page.goto(landing+'/whitepaper')
   assert.equal(paper.status(),200)
   assert.ok(await page.evaluate(()=>document.documentElement.scrollWidth<=innerWidth),'whitepaper at '+width)
   assert.ok(await page.isVisible('.contents a[href="#limits"]'))
   if([1440,390].includes(width))await page.screenshot({path:out+'/asof-whitepaper-'+width+'.png',fullPage:true})
   await page.click('.paper .pill')
   await page.waitForURL(landing+'/demo#seal')
   await page.waitForSelector('#verdict code')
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
    assert.ok(!(await page.textContent('body')).includes('Hardbound'))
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
    if(path==='/demo'){
     assert.equal(await page.textContent('#rows td'),latest)
     assert.equal(await page.textContent('#amount'),'£4,862.40')
     if([1440,390,320].includes(width))await page.screenshot({path:out+'/asof-demo-'+width+'.png',fullPage:true})
     const tryOffline=async(expected,masked=false)=>{
      await page.click('#try-outage')
      assert.equal(await page.isVisible('#saved-example'),false)
      assert.equal(await page.textContent('#saved-amount'),'')
      if(masked)assert.equal(await page.textContent('#show-saved'),'Reveal saved amount')
      await page.context().setOffline(true)
      try{
       await page.click('#show-saved')
       assert.equal(await page.textContent('#saved-amount'),expected)
       assert.ok(await page.locator('#outage').evaluate(el=>el.scrollWidth<=el.clientWidth))
       assert.equal(await page.getAttribute('#saved-example a','href'),'/#waitlist')
       if(width===390 && expected==='£4,862.40')await page.screenshot({path:out+'/asof-outage.png'})
       await page.keyboard.press('Escape')
       await page.waitForFunction(()=>document.activeElement.id==='try-outage' && !document.querySelector('#saved-amount').textContent)
      }finally{await page.context().setOffline(false)}
     }
     await tryOffline('£4,862.40')
     await page.click('[data-days="7"]')
     await page.focus('#plot')
     await page.keyboard.press('Home')
     assert.equal(await page.getAttribute('#plot','aria-valuenow'),'1')
     await page.keyboard.press('End')
     assert.equal(await page.getAttribute('#plot','aria-valuenow'),'7')
     await page.click('#edit')
     assert.equal(await page.evaluate(()=>document.activeElement.id),'sample')
     await page.fill('#sample','1.001')
     await page.click('#sample-form [type=submit]')
     assert.equal(await page.getAttribute('#sample','aria-invalid'),'true')
     await page.fill('#sample','14,09')
     await page.click('#sign')
     if(width===390)await page.screenshot({path:out+'/asof-entry.png'})
     await page.click('#sample-form [type=submit]')
     assert.equal(await page.textContent('#amount'),'−£14.09')
     assert.equal(await page.textContent('#rows td:nth-child(2)'),'−£14.09')
     await page.click('#edit')
     await page.fill('#sample','0')
     await page.keyboard.press('Enter')
     assert.equal(await page.textContent('#amount'),'£0.00')
     await page.click('#feedback button')
     assert.equal(await page.textContent('#amount'),'−£14.09')
     await page.click('#visibility')
     await tryOffline('−£14.09',true)
     assert.equal(await page.textContent('#amount'),'••••••')
     assert.equal(await page.isVisible('#plot'),false)
     assert.equal(await page.getAttribute('#plot','aria-valuetext'),null)
     assert.doesNotMatch(await page.innerText('#rows'),/[£$]/)
     await page.reload()
     assert.equal(await page.textContent('#amount'),'••••••')
     await page.click('#visibility')
     assert.equal(await page.textContent('#amount'),'£4,862.40')
     await page.click('#edit')
     await page.keyboard.press('Escape')
     assert.equal(await page.evaluate(()=>document.activeElement.id),'edit')
     await page.click('.account[data-index="1"]')
     assert.match(await page.textContent('#label'),/USD/)
     await page.click('#edit')
     await page.fill('#sample','9999999.99')
     await page.click('#sample-form [type=submit]')
     assert.equal(await page.textContent('#amount'),'$9,999,999.99')
     await tryOffline('$9,999,999.99')
     assert.ok(await page.evaluate(()=>document.documentElement.scrollWidth<=innerWidth))
     await page.click('#all')
     await page.waitForSelector('#rows tr:nth-child(30)')
     assert.equal(await page.locator('#rows tr').count(),30)
     assert.ok((await page.locator('#rows tr').first().boundingBox()).y<700)
     await page.click('[data-index="0"]')
     if(width===390)await page.screenshot({path:out+'/asof-history.png'})
     await page.click('.web-nav a[href="#overview"]')
     await page.waitForSelector('#plot:visible')
     for(const step of ['save','outage'])assert.equal(await page.getAttribute('[data-step='+step+']','aria-pressed'),null)
     await page.click('[data-step=seal]')
     await page.waitForSelector('#verdict code')
     assert.equal(await page.getAttribute('.web-nav [aria-current]','href'),'#seal')
     assert.match(await page.textContent('#verdict'),/Intact/)
     const sealed=async name=>{
      const file=out+'/sealed-'+name+'.json'
      fs.writeFileSync(file,await page.evaluate(()=>sealedLog()))
      return spawnSync('python3',[__dirname+'/../verify_seal.py',file],{encoding:'utf8'})
     }
     if(width===390){
      const good=await sealed('good')
      assert.equal(good.status,2,good.stdout+good.stderr)
      assert.match(good.stdout,/INTACT, NOT PINNED[^]*typed in by the owner/)
      const head=/Head\s+([0-9a-f]{64})/.exec(good.stdout)[1]
      assert.equal(await page.textContent('#verdict code'),head)
     }
     for(const cheat of ['#forge','#erase']){
      await page.click(cheat)
      await page.waitForSelector('#verdict.broken')
      assert.equal(await page.locator('#chain .bad').count(),1)
      assert.ok(await page.evaluate(()=>document.documentElement.scrollWidth<=innerWidth))
      if(width===390){
       const bad=await sealed(cheat.slice(1))
       assert.equal(bad.status,1,bad.stdout)
       if(cheat==='#forge')await page.screenshot({path:out+'/asof-seal-broken.png',fullPage:true})
      }
      await page.click('#repair')
      await page.waitForSelector('#verdict:not(.broken) code')
     }
     assert.equal(await page.getAttribute('[data-step=seal]','aria-pressed'),null)
     assert.equal(await page.locator('.steps .done').count(),3)
     await page.click('.web-nav a[href="#overview"]')
     await page.waitForSelector('#plot:visible')
     await page.locator('[data-guide]:visible').last().click()
     await page.waitForSelector('#guide[open]')
     assert.equal(await page.textContent('#guideTitle'),'Demo guide')
     assert.match(await page.textContent('#guide'),/Simulate an outage/)
     if(width===390)await page.screenshot({path:out+'/asof-demo-guide.png'})
     await page.keyboard.press('Escape')
    }
   }
   console.log(width,'OK')
  }
  assert.deepEqual(errors,[])
 }finally{await browser?.close();web.kill()}
}
run().catch(e=>{console.error(e); process.exitCode=1})
