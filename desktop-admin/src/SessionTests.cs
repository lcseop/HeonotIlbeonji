using System;
using System.IO;
using System.Net;
using System.Net.Http;
using System.Threading;
using System.Threading.Tasks;

namespace HeonotDesk {
 public static class SessionTests {
  sealed class Feed : HttpMessageHandler {
   public int Upgrades;
   protected override Task<HttpResponseMessage> SendAsync(HttpRequestMessage request,CancellationToken cancellation){
    bool upgrade=request.RequestUri.AbsolutePath=="/api/admin/native-session";
    if(request.Headers.Authorization==null||request.Headers.Authorization.Parameter!=(upgrade?"legacy-local-test":"device.local-test"))throw new Exception("Unexpected credential");
    if(upgrade)Interlocked.Increment(ref Upgrades);
    return Task.FromResult(new HttpResponseMessage(HttpStatusCode.OK){Content=new StringContent(upgrade?"{\"token\":\"device.local-test\"}":"{\"requests\":[]}")});
   }
  }
  public static int Run(string output){
   try{
    string before=Session.Load();var feed=new Feed();
    using(var api=new Api(feed)){
     api.Token="legacy-local-test";
     Task.WhenAll(api.Call("/api/admin/native-requests"),api.Call("/api/admin/native-requests")).GetAwaiter().GetResult();
     if(api.Token!="device.local-test"||feed.Upgrades!=1)throw new Exception("Login upgrade was not reused");
     api.Call("/api/admin/native-requests").GetAwaiter().GetResult();
     if(feed.Upgrades!=1)throw new Exception("Persistent login was unnecessarily exchanged");
    }
    if(Session.Load()!=before)throw new Exception("An unrelated saved login was changed");
    File.WriteAllText(output,"Windows persistent login: legacy upgrade, concurrent requests, reuse and saved-login isolation passed. No network requests or customer data.");return 0;
   }catch(Exception ex){File.WriteAllText(output,ex.GetType().Name+": "+ex.Message);return 1;}
  }
 }
}
