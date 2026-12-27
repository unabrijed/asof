// Offline renderer. Run with Chrome and playwright-core from the workspace.
// Only two original brand SVGs and the text below feed the share previews.
const {chromium}=require('playwright-core')
const path=require('node:path'), fs=require('node:fs')
async function render(){
  const browser=await chromium.launch({channel:'chrome',headless:true})
  try{
    const folder=path.join(__dirname,'src/brand')
    const brand=fs.readFileSync(path.join(folder,'asof-reverse.svg'),'utf8')
    const page=await browser.newPage({viewport:{width:1200,height:630}})
    await page.setContent(`<!doctype html><html lang="en-GB"><meta charset="utf-8">
    <style>
      *{box-sizing:border-box}body{margin:0;width:1200px;height:630px;overflow:hidden;color:#fff;background:#101010;font:500 36px/1.22 -apple-system,BlinkMacSystemFont,"Helvetica Neue",Arial,sans-serif;letter-spacing:-.023em}
      header{display:flex;justify-content:space-between;align-items:center;margin:55px 65px}
      header>svg{display:block;width:195px}
      aside{display:flex;align-items:center;border-radius:80px;background:#fff;color:#111;font-size:31px;font-weight:580;padding:16px 29px;gap:21px}
      aside svg{width:28px}
      main{position:absolute;left:64px;top:185px}
      h1{margin:0 0 24px -4px;font-size:100px;font-weight:500;line-height:1;letter-spacing:-.049em}
      em{display:block;font:italic 1.15em/.99 'Times New Roman',serif;letter-spacing:-.045em}
      p{margin:0;color:#e4e4e4;font-size:42px;line-height:1.16;letter-spacing:-.02em}
      article{position:absolute;right:65px;top:215px;background:linear-gradient(130deg,#1b1b1b,#272727);border:1.6px solid #727272;border-radius:38px;width:497px;padding:38px 40px 41px;font-size:31px;color:#ddd;letter-spacing:-.018em;font-weight:420;box-shadow:0 20px 35px #0004}
      article svg{float:right;width:37px;margin-top:4px}
      strong{display:block;margin:14px 0 17px -4px;color:white;font-size:85px;line-height:1.04;font-weight:550;letter-spacing:-.035em}
      .wave{position:absolute;left:0;top:0;z-index:-1}
    </style>
    <svg class="wave" width="1200" height="630" fill="none" stroke="#fff" stroke-width=".85" stroke-opacity=".24" aria-hidden="true"></svg>
    <header>${brand}<aside>Join the waitlist <svg viewBox="0 0 24 24"><path d="M4 20 20 4M5 4h15v15" fill="none" stroke="currentColor" stroke-width="2.2" stroke-linecap="round"/></svg></aside></header>
    <main><h1>Bank app <em>down?</em></h1><p>See your last saved<br>balance offline.</p></main>
    <article><svg viewBox="0 0 36 24" fill="none" stroke="currentColor" stroke-width="2.2"><path d="M1 12Q18-10 35 12Q18 34 1 12Z"/><circle cx="18" cy="12" r="5"/></svg>Last saved<strong>£4,862.40</strong>24 December · 08:14</article></html>`)
    await page.evaluate(async()=>{
      const g=document.querySelector('.wave')
      for(let i=0;i<33;i++){
        const p=document.createElementNS('http://www.w3.org/2000/svg','path')
        const q=i/32
        p.setAttribute('d','M-5 '+(565+110*q)+' C415 '+(755-84*q)+' 548 '+(532+191*q)+' 720 '+(515-39*q)+' S1060 '+(364-275*q)+' 1205 '+(503-291*q))
        g.appendChild(p)
      }
      await document.fonts.ready
    })
    await page.screenshot({path:path.join(folder,'social-waitlist.png')})
    await page.evaluate(()=>document.querySelector('aside').remove())
    await page.screenshot({path:path.join(folder,'social.png')})
  }finally{await browser.close()}
}
render().catch(e=>{console.error(e);process.exitCode=1})
