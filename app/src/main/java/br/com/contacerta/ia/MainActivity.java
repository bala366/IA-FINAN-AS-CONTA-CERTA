package br.com.contacerta.ia;

import android.app.Activity;
import android.os.Bundle;
import android.content.Intent;
import android.database.sqlite.SQLiteDatabase;
import android.database.Cursor;
import android.speech.RecognizerIntent;
import android.speech.tts.TextToSpeech;
import android.webkit.*;
import android.net.Uri;
import android.graphics.*;
import android.graphics.pdf.PdfDocument;
import android.text.TextUtils;
import android.content.ClipData;
import java.text.NumberFormat;
import org.json.*;
import java.util.*;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.zip.*;

public class MainActivity extends Activity {
    private WebView web;
    private SQLiteDatabase db;
    private TextToSpeech tts;
    private boolean ready=false;
    private byte[] pendingZip;
    private static final int SPEECH=101, EXPORT=102;
    @Override public void onCreate(Bundle state) {
        super.onCreate(state);
        db=openOrCreateDatabase("financeiro_ia.db",MODE_PRIVATE,null);
        db.execSQL("CREATE TABLE IF NOT EXISTS ledger (id INTEGER PRIMARY KEY, data TEXT NOT NULL)");
        if(state!=null) pendingZip=state.getByteArray("zip");
        tts=new TextToSpeech(this,status->{ if(status==TextToSpeech.SUCCESS && tts!=null) ready=tts.setLanguage(new Locale("pt","BR"))>=0; });
        web=new WebView(this);
        web.getSettings().setJavaScriptEnabled(true);
        web.getSettings().setAllowFileAccess(false);
        web.getSettings().setAllowContentAccess(false);
        web.getSettings().setBlockNetworkLoads(true);
        web.setWebViewClient(new WebViewClient(){ @Override public boolean shouldOverrideUrlLoading(WebView v,WebResourceRequest r){return true;} });
        web.addJavascriptInterface(new Bridge(),"Android");
        setContentView(web);
        web.loadUrl("file:///android_asset/index.html");
    }
    @Override protected void onSaveInstanceState(Bundle b){super.onSaveInstanceState(b); /* avoid large bundle; regenerate export if process is killed */}
    private void js(String fn,String arg){runOnUiThread(()->web.evaluateJavascript(fn+"("+JSONObject.quote(arg)+")",null));}
    public class Bridge {
        @JavascriptInterface public String load(){try(Cursor c=db.rawQuery("SELECT data FROM ledger WHERE id=1",null)){return c.moveToFirst()?c.getString(0):"";}}
        @JavascriptInterface public String sourceId(){return UUID.randomUUID().toString();}
        @JavascriptInterface public boolean save(String value){try{new JSONObject(value);db.execSQL("INSERT OR REPLACE INTO ledger(id,data) VALUES(1,?)",new Object[]{value});return true;}catch(Exception e){return false;}}
        @JavascriptInterface public void speak(String text){runOnUiThread(()->{if(ready)tts.speak(text,TextToSpeech.QUEUE_FLUSH,null,"cc");});}
        @JavascriptInterface public void listen(){runOnUiThread(()->{try{if(tts!=null)tts.stop(); Intent i=new Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH);i.putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL,RecognizerIntent.LANGUAGE_MODEL_FREE_FORM);i.putExtra(RecognizerIntent.EXTRA_LANGUAGE,"pt-BR");i.putExtra(RecognizerIntent.EXTRA_PREFER_OFFLINE,true);i.putExtra(RecognizerIntent.EXTRA_MAX_RESULTS,1);i.putExtra(RecognizerIntent.EXTRA_PROMPT,"Fale seu comando financeiro");startActivityForResult(i,SPEECH);}catch(Exception e){js("voiceError","Reconhecimento indisponível. Use o teclado ou instale um serviço de voz em português.");}});}
        @JavascriptInterface public void generatePdf(String json){runOnUiThread(()->{try{createPdf(new JSONObject(json));js("pdfDone","PDF gerado e salvo em Meus PDFs.");}catch(Exception e){js("voiceError","Falha ao gerar PDF: "+e.getMessage());}});}
        @JavascriptInterface public String listPdfs(){return listReports().toString();}
        @JavascriptInterface public void openPdf(String id){runOnUiThread(()->launchPdf(id,false));}
        @JavascriptInterface public void sharePdf(String id){runOnUiThread(()->launchPdf(id,true));}
        @JavascriptInterface public void exportZip(String json){runOnUiThread(()->{try{pendingZip=makeZip(json);Intent i=new Intent(Intent.ACTION_CREATE_DOCUMENT);i.addCategory(Intent.CATEGORY_OPENABLE);i.setType("application/zip");i.putExtra(Intent.EXTRA_TITLE,"Conta_Certa_IA_V006_"+java.time.LocalDate.now()+".zip");startActivityForResult(i,EXPORT);}catch(Exception e){js("voiceError","Falha ao preparar exportação: "+e.getMessage());}});}
    }
    @Override protected void onActivityResult(int request,int result,Intent data){super.onActivityResult(request,result,data);if(request==SPEECH){if(result==RESULT_OK&&data!=null){ArrayList<String> a=data.getStringArrayListExtra(RecognizerIntent.EXTRA_RESULTS);if(a!=null&&!a.isEmpty())js("voiceResult",a.get(0));else js("voiceError","Não ouvi um comando.");}}else if(request==EXPORT){if(result==RESULT_OK&&data!=null&&data.getData()!=null){try{if(pendingZip==null)throw new IOException("Gere o ZIP novamente.");try(OutputStream out=getContentResolver().openOutputStream(data.getData(),"w")){if(out==null)throw new IOException("Destino indisponível");out.write(pendingZip);}js("exportDone","ZIP salvo com sucesso.");}catch(Exception e){js("voiceError","Não foi possível salvar: "+e.getMessage());}}pendingZip=null;}}
    private File reportsDir(){File d=new File(getFilesDir(),"reports");d.mkdirs();return d;}
    private File reportFile(String id){if(!id.matches("[a-f0-9-]{36}"))throw new IllegalArgumentException("Identificador inválido");return new File(reportsDir(),id+".pdf");}
    private JSONArray listReports(){JSONArray result=new JSONArray();File[] files=reportsDir().listFiles((dir,name)->name.endsWith(".json"));if(files==null)return result;Arrays.sort(files,Comparator.comparingLong(File::lastModified).reversed());for(File f:files){try{JSONObject j=new JSONObject(new String(java.nio.file.Files.readAllBytes(f.toPath()),StandardCharsets.UTF_8));if(reportFile(j.getString("id")).isFile())result.put(j);}catch(Exception ignored){}}return result;}
    private void launchPdf(String id,boolean share){try{File f=reportFile(id);if(!f.isFile())throw new IOException("PDF não encontrado.");Uri u=Uri.parse("content://"+getPackageName()+".reports/"+id+".pdf");Intent i=new Intent(share?Intent.ACTION_SEND:Intent.ACTION_VIEW);if(share){i.setType("application/pdf");i.putExtra(Intent.EXTRA_STREAM,u);}else i.setDataAndType(u,"application/pdf");i.setClipData(ClipData.newRawUri("Relatório PDF",u));i.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);startActivity(Intent.createChooser(i,share?"Compartilhar PDF":"Abrir PDF para imprimir"));}catch(Exception e){js("voiceError","Não foi possível abrir. Instale um leitor de PDF ou use Compartilhar.");}}
    private String brl(long cents){return NumberFormat.getCurrencyInstance(new Locale("pt","BR")).format(java.math.BigDecimal.valueOf(cents,2));}
    private String brdate(String iso){return iso.substring(8,10)+"/"+iso.substring(5,7)+"/"+iso.substring(0,4);}
    private void pdfText(Canvas c,Paint p,String text,float x,float y,float size,int color,boolean bold){p.setColor(color);p.setTextSize(size);p.setTypeface(Typeface.create("sans-serif",bold?Typeface.BOLD:Typeface.NORMAL));c.drawText(text,x,y,p);}
    private String fit(Paint p,String t,float width,float size){p.setTextSize(size);return TextUtils.ellipsize(t,new android.text.TextPaint(p),width,TextUtils.TruncateAt.END).toString();}
    private void createPdf(JSONObject r)throws Exception{
        String id=UUID.randomUUID().toString();File target=reportFile(id),tmp=new File(reportsDir(),id+".tmp");JSONArray rows=r.getJSONArray("rows");int n=rows.length(),pageSize=25,pages=Math.max(1,(n+pageSize-1)/pageSize);int blue=Color.rgb(13,43,91),green=Color.rgb(8,125,67),red=Color.rgb(197,44,54),black=Color.rgb(25,35,48);Paint p=new Paint(Paint.ANTI_ALIAS_FLAG);
        PdfDocument pdf=new PdfDocument();try{
            for(int pg=0;pg<pages;pg++){PdfDocument.Page page=pdf.startPage(new PdfDocument.PageInfo.Builder(595,842,pg+1).create());Canvas c=page.getCanvas();p.setColor(blue);c.drawRect(0,0,595,78,p);Bitmap logo=BitmapFactory.decodeResource(getResources(),br.com.contacerta.ia.R.drawable.conta_certa_logo);if(logo!=null){c.drawBitmap(logo,null,new Rect(24,13,78,67),p);logo.recycle();}pdfText(c,p,"Conta Certa IA • Finanças",90,34,20,Color.WHITE,true);pdfText(c,p,"Relatório de entradas e saídas",90,56,12,Color.WHITE,false);
                pdfText(c,p,fit(p,"Conta(s): "+r.getString("account"),540,12),26,101,12,blue,true);pdfText(c,p,"Período: "+brdate(r.getString("from"))+" a "+brdate(r.getString("to"))+" • "+r.getString("filter"),26,119,11,black,false);
                pdfText(c,p,"Saldo anterior: "+brl(r.getLong("opening")),26,143,11,black,true);pdfText(c,p,"Receitas: "+brl(r.getLong("income")),26,161,11,green,true);pdfText(c,p,"Despesas: "+brl(r.getLong("expense")),303,161,11,red,true);pdfText(c,p,"Saldo final: "+brl(r.getLong("closing")),303,143,11,r.getLong("closing")<0?red:blue,true);pdfText(c,p,"Transferências: + "+brl(r.optLong("transferIn"))+" / - "+brl(r.optLong("transferOut"))+" • Lista conforme filtro.",26,179,9,black,false);
                p.setColor(blue);c.drawRect(26,190,569,212,p);String[] head={"Nº","Data","Conta","Descrição","Valor (R$)"};float[] x={31,75,145,258,454};for(int j=0;j<head.length;j++)pdfText(c,p,head[j],x[j],205,10,Color.WHITE,true);
                if(n==0)pdfText(c,p,"Nenhum lançamento neste período.",31,236,12,black,false);
                for(int j=pg*pageSize;j<Math.min(n,(pg+1)*pageSize);j++){JSONObject e=rows.getJSONObject(j);int k=j-pg*pageSize;float y=225+k*22; if(k%2==0){p.setColor(Color.rgb(241,245,249));c.drawRect(26,y-11,569,y+8,p);}pdfText(c,p,String.valueOf(e.getInt("id")),31,y+3,9,black,false);pdfText(c,p,brdate(e.getString("day")),75,y+3,9,black,false);pdfText(c,p,fit(p,e.getString("account_name"),105,9),145,y+3,9,black,false);pdfText(c,p,fit(p,e.getString("description")+" • "+e.optString("method","Não informada"),188,9),258,y+3,9,black,false);boolean inc=e.getString("kind").equals("Entrada");String val=(inc?"+ ":"- ")+brl(e.getLong("amount"));pdfText(c,p,fit(p,val,110,9),454,y+3,9,inc?green:red,true);}
                pdfText(c,p,"Conta Certa IA V006 • Página "+(pg+1)+" de "+pages,26,817,10,blue,false);pdf.finishPage(page);
            }
            try(FileOutputStream out=new FileOutputStream(tmp)){pdf.writeTo(out);}if(!tmp.renameTo(target))throw new IOException("Não foi possível salvar o relatório.");JSONObject meta=new JSONObject();meta.put("id",id);meta.put("title","Relatório • "+r.getString("account"));meta.put("detail",brdate(r.getString("from"))+" a "+brdate(r.getString("to"))+" • "+r.getString("filter"));try(FileOutputStream out=new FileOutputStream(new File(reportsDir(),id+".json"))){out.write(meta.toString().getBytes(StandardCharsets.UTF_8));}
        }catch(Exception e){tmp.delete();target.delete();new File(reportsDir(),id+".json").delete();throw e;}finally{pdf.close();}
    }
    private byte[] makeZip(String json)throws Exception {
        JSONObject p=new JSONObject(json);byte[] raw=json.getBytes(StandardCharsets.UTF_8);StringBuilder hex=new StringBuilder();for(byte b:MessageDigest.getInstance("SHA-256").digest(raw))hex.append(String.format(Locale.ROOT,"%02x",b&255));
        JSONArray a=p.getJSONArray("accounts"),e=p.getJSONArray("entries");int active=0;for(int i=0;i<e.length();i++)if(e.getJSONObject(i).getInt("deleted")==0)active++;
        JSONObject m=new JSONObject();m.put("schema",p.getString("schema"));m.put("schema_version",1);m.put("source_id",p.getString("source_id"));m.put("export_id",p.getString("export_id"));m.put("sha256_dados_json",hex.toString());m.put("accounts",a.length());m.put("entries",e.length());m.put("active_entries",active);
        ByteArrayOutputStream buffer=new ByteArrayOutputStream();try(ZipOutputStream z=new ZipOutputStream(buffer)){add(z,"manifesto.json",m.toString(2).getBytes(StandardCharsets.UTF_8));add(z,"dados.json",raw);add(z,"contas.csv",csv(a,new String[]{"external_id","id","name","opening","balance","created"}));add(z,"lancamentos.csv",csv(e,new String[]{"external_id","id","account_external_id","account_name","kind","amount","description","method","transfer_id","day","deleted","created"}));add(z,"LEIA-ME.txt","Conta Certa IA Android V006. Valores em centavos; deleted=1 indica exclusão. Importador V051 ainda precisa ser implementado. ZIP não criptografado; proteja seus dados.".getBytes(StandardCharsets.UTF_8));}return buffer.toByteArray();
    }
    private byte[] csv(JSONArray a,String[] fields)throws JSONException {StringBuilder s=new StringBuilder("\uFEFF").append(String.join(";",fields)).append("\r\n");for(int i=0;i<a.length();i++){JSONObject r=a.getJSONObject(i);for(int j=0;j<fields.length;j++){if(j>0)s.append(';');Object o=r.opt(fields[j]);String v=o==null?"":o.toString();if(o instanceof String&&!v.isEmpty()&&"=+-@\t\r".indexOf(v.charAt(0))>=0)v="'"+v;s.append('"').append(v.replace("\"","\"\"")).append('"');}s.append("\r\n");}return s.toString().getBytes(StandardCharsets.UTF_8);}
    private void add(ZipOutputStream z,String name,byte[] b)throws IOException{z.putNextEntry(new ZipEntry(name));z.write(b);z.closeEntry();}
    @Override protected void onDestroy(){if(tts!=null){tts.stop();tts.shutdown();}if(web!=null){web.removeJavascriptInterface("Android");web.destroy();}if(db!=null)db.close();super.onDestroy();}
}
