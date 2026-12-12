# ModeratorPro

Paper / Spigot **1.20.1 → 1.21.4** moderasyon eklentisi. Discord webhook, ceza paneli (GUI) ve izin sistemi içerir.

## Derleme
Gereksinim: **JDK 17+** ve **Maven**

```
mvn clean package
```
Çıktı: `target/ModeratorPro-1.0.0.jar` → sunucunun `plugins/` klasörüne at.

## Discord webhook
`plugins/ModeratorPro/config.yml` içinde:
```yaml
webhook:
  enabled: true
  url: "https://discord.com/api/webhooks/...."
  report-url: ""   # /report için ayrı kanal (boşsa url kullanılır)
```
Discord'da: Kanal Ayarları → Entegrasyonlar → Webhooklar → Yeni Webhook → URL'yi kopyala.
Ayarları değiştirince `/modreload` yeterli.

## Süre formatı
`30sn` `30dk` `6sa` `1d` (gün) `2hf` (hafta) `1ay` `1y` — birleştirilebilir: `1d12sa`
(İngilizce: `s m h d w` de çalışır)

## Komutlar
| Komut | İzin |
|---|---|
| /ban, /tempban, /ipban | modpro.ban / tempban / ipban |
| /unban, /unbanip | modpro.unban / unbanip |
| /mute, /tempmute, /unmute | modpro.mute / tempmute / unmute |
| /kick, /kickall | modpro.kick / kickall |
| /warn, /unwarn, /warnings | modpro.warn / unwarn / warnings |
| /history (sicil), /check (bilgi), /alts | modpro.history / check / alts |
| /sohbet <kapat\|aç\|temizle>, /sohbetkapat, /sohbetac, /sohbettemizle | modpro.chat |
| /yavasmod <sn> | modpro.slowmode |
| /freeze, /unfreeze | modpro.freeze |
| /vanish | modpro.vanish (+ modpro.vanish.see) |
| /invsee | modpro.invsee (+ modpro.invsee.edit) |
| /sc [mesaj] | modpro.staffchat |
| /report | modpro.report (herkes) |
| /banlist, /mutelist | modpro.banlist / mutelist |
| /cezapanel <oyuncu> | modpro.panel |
| /modreload | modpro.reload |

Ekstra izinler: `modpro.notify` (sessiz ceza/rapor bildirimleri), `modpro.bypass` (ceza yemez), `modpro.chat.bypass`, `modpro.ip`, `modpro.*` (hepsi).

Cezalarda `-s` yazarsan duyuru sadece yetkililere gider: `/ban Oyuncu -s Hile`

## Notlar
- Vanilla `/ban` `/kick` komutlarını bu eklenti devralır. Vanilla'ya `/minecraft:ban` ile ulaşılır.
- Veriler `plugins/ModeratorPro/data.yml` dosyasında tutulur.
- Çevrimdışı oyuncu sadece sunucuya en az bir kez girdiyse (ismi kayıtlıysa) güvenilir şekilde cezalandırılır.
