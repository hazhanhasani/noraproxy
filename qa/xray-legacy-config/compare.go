package main
import (
 "crypto/sha256"
 "encoding/json"
 "fmt"
 "os"
 "github.com/xtls/xray-core/infra/conf"
 "google.golang.org/protobuf/proto"
)
func main(){
 b,err:=os.ReadFile(os.Args[1]);if err!=nil{panic(err)}
 var rows []struct{Name string;Config json.RawMessage}
 if err=json.Unmarshal(b,&rows);err!=nil{panic(err)}
 for _,row:=range rows{
  var config conf.OutboundDetourConfig
  if err=json.Unmarshal(row.Config,&config);err!=nil{panic(err)}
  built,err:=config.Build();if err!=nil{panic(fmt.Sprintf("%s: %v",row.Name,err))}
  msg,err:=built.ProxySettings.GetInstance();if err!=nil{panic(err)}
  proxy,err:=proto.MarshalOptions{Deterministic:true}.Marshal(msg.(proto.Message));if err!=nil{panic(err)}
  fmt.Printf("%s %s %x\n",row.Name,built.ProxySettings.Type,sha256.Sum256(proxy))
 }
}
