export async function geminiEndpoint(key:string) {
  const base = 'https://generativelanguage.googleapis.com/v1beta/';
  const headers = {'x-goog-api-key':key,'Content-Type':'application/json'};
  const list = await fetch(base+'models',{headers});
  if (!list.ok) throw Error('Check your Gemini API key and connection.');
  const models: {name:string,supportedGenerationMethods:string[]}[] = (await list.json()).models;
  const model = models.filter(m=>/^models\/gemini-[\d.]+-flash$/.test(m.name) && m.supportedGenerationMethods.includes('generateContent'))
    .sort((a,b)=>b.name.localeCompare(a.name,undefined,{numeric:true}))[0];
  if (!model) throw Error('No compatible Gemini model was found.');
  return {url:base+model.name+':generateContent', headers};
}
