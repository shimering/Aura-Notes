const { chromium } = require('playwright');
const assert = require('node:assert/strict');
const { PDFDocument, rgb } = require('pdf-lib');
const fs = require('node:fs/promises');
async function check(browser, width, height) {
  const page = await browser.newPage({ hasTouch:true, isMobile:true, viewport:{width,height} });
  page.setDefaultTimeout(8000);
  await page.route('**/*',route=>{
    const path = new URL(route.request().url()).pathname;
    if (path==='/') return route.fulfill({path:'dist/index.html'});
    if (path.startsWith('/assets/') && !path.includes('..')) return route.fulfill({path:'dist'+path,...(path.endsWith('.mjs')?{contentType:'text/javascript'}:{})});
    return route.abort();
  });
  page.on('pageerror', e=>console.error(e.message));
  await page.goto('https://workspace.test/');
  const button = name=>page.getByRole('button',{name,exact:true});
  const tap = name=>button(name).tap();
  const tools = async()=>{
    await page.getByRole('button',{name:/^Pages, /}).tap();
    await tap('Note tools');
  };
  try {
    await tap('Notes list');
    await tap('Create new note');
    await tools();
    const pdf = await PDFDocument.create();
    for(const word of ['Alpha','Beta']){
      const sheet=pdf.addPage([400,550]);
      sheet.drawRectangle({x:0,y:0,width:400,height:550,color:rgb(.4,.8,1)});
      sheet.drawText(word,{x:50,y:400,size:34});
    }
    await page.getByLabel('Choose PDF').setInputFiles({name:'example.pdf',mimeType:'application/pdf',buffer:Buffer.from(await pdf.save())});
    await tap('Import pages');
    await button('Pages, 2 of 3').waitFor();
    await page.locator('.note-paper > img').waitFor();
    await page.getByRole('tab',{name:'Draw',exact:true}).tap();
    await page.waitForTimeout(350); const bounds=await page.locator('.ink-canvas').boundingBox();  const cdp=await page.context().newCDPSession(page);
    for(const [type,x] of [['mousePressed',300],['mouseMoved',420],['mouseReleased',420]]){
      await cdp.send('Input.dispatchMouseEvent',{type,x:bounds.x+bounds.width/2+x-350,y:330,pointerType:'pen',button:'left',buttons:type==='mouseReleased'?0:1,force:.7});
    }
    assert.ok(await button('Undo stroke').isEnabled());
    await tools();
    if (process.env.AURA_QA_DIR) await page.screenshot({path:process.env.AURA_QA_DIR+'/'+width+'-tools.png'});
    await tap('Bookmark page');
    await tap('Move page earlier');
    await button('Remove bookmark').waitFor();
    await tap('Summary');
    await tap('Local highlights');
    const summary=await page.locator('textarea[aria-label=Summary]').inputValue();
    assert.match(summary,/Alpha/);
    assert.match(summary,/Beta/);
    await tap('Links');
    await tap('Show in templates');
    await page.getByRole('button',{name:/^\+ .*Welcome/}).tap();
    await page.getByRole('button',{name:/^Unlink .*Welcome/}).waitFor();
    await tap('Document');
    await tap('Prepare PDF');
    const link=page.getByRole('link',{name:'Download PDF'});
    await link.waitFor({timeout:20000});
    const [download]=await Promise.all([page.waitForEvent('download'),link.tap()]);
    const exported=await PDFDocument.load(await fs.readFile(await download.path()));
    assert.equal(exported.getPageCount(),3);
    const images=exported.context.enumerateIndirectObjects().map(([,o])=>o).filter(o=>o.dict?.get(require('pdf-lib').PDFName.of('Subtype'))?.toString()==='/Image');
    assert.equal(images.length,3);
    const coverage=await page.evaluate(async data=>{
      const img=new Image();img.src='data:image/jpeg;base64,'+data;await img.decode();
      const canvas=document.createElement('canvas');canvas.width=img.width;canvas.height=img.height;
      const ctx=canvas.getContext('2d');ctx.drawImage(img,0,0);
      const pixels=ctx.getImageData(0,0,img.width,img.height).data;
      let blue=0, ink=0;
      for(let i=0;i<pixels.length;i+=4){
        if(pixels[i+2]-pixels[i]>100)blue++;
        const x = (i/4)%img.width;
        if(x>img.width*.48 && x<img.width*.52 && pixels[i]<90 && pixels[i+1]<130 && pixels[i+2]<170)ink++;
      }
      return {blue,ink};
    },Buffer.from(images[0].contents).toString('base64'));
    assert.ok(coverage.ink>10,'Pen annotation missing from exported page');
    assert.ok(coverage.blue>100000,'PDF background missing');
    await tap('Close note tools');
    await page.reload();
    await button('Pages, 1 of 3').waitFor();
    await tap('Notes list');
    await page.getByLabel('Search notes').fill('Beta');
    await tap('Smart folders');
    await page.getByLabel('Smart folder name').fill('Project');
    await tap('Save smart folder');
    await tap('Show all notes');
    await tap('Smart folders');
    await tap('Project');
    await tap('Untitled Note');
    await button('Pages, 3 of 3').waitFor();
    await tap('Notes list');
    await tap('New note from template');
    await page.getByRole('menuitem',{name:/Untitled Note/}).tap();
    await button('Pages, 1 of 3').waitFor();
    await tools();
    await tap('Summary');
    await tap('Local highlights');
    await tap('Add summary as a page');
    await button('Pages, 4 of 4').waitFor();
    assert.match(await page.locator('.note-paper').innerText(),/Alpha/);
    console.log(width,height,'PDF import, ink, bookmark, reorder, highlights, links, template, export, smart folder and search passed');
  } catch(e) {
    console.log(await page.locator('dialog[open]').allTextContents());
    throw e;
  } finally {await page.close();}
}
(async()=>{
  const browser=await chromium.launch({channel:'chrome'});
  try {for(const size of [[820,1180],[1400,731],[640,600]])await check(browser,...size);}
  finally {await browser.close();}
})().catch(e=>{console.error(e);process.exitCode=1});
