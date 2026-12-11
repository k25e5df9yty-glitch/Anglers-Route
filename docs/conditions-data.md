# 釣果の環境情報

撮影時刻と撮影地点が分かった釣果について、日本周辺の環境情報を取得する。時刻は日本時間で扱い、時間別データは撮影時刻が属する1時間を表示する。観測値とモデル、予測、端末での概算は表示上区別する。取得できない値は空欄にして出典と取得状態を示す。

| 情報 | 出典と表示の意味 |
| --- | --- |
| 天気・風向風速 | [Open-Meteo 過去気象 API](https://open-meteo.com/en/docs/historical-weather-api) の再解析。過去7日間は更新待ちを避けるため [Open-Meteo の予報 API](https://open-meteo.com/en/docs) の時間別モデルを使う。風は地上10 m のモデル値。 |
| 海面水温 | [Open-Meteo Marine API](https://open-meteo.com/en/docs/marine-weather-api) による Météo-France 海面水温モデル。20 km 以内に応答の海面格子があり、指定時刻の値がある場合に表示する。表示対象は海面の推算温度。 |
| 毎時潮位 | [気象庁 潮位表](https://www.data.jma.go.jp/kaiyou/db/tide/suisan/index.php) の年別地点一覧と[時間別の予測値](https://www.data.jma.go.jp/kaiyou/db/tide/suisan/readme.html)。50 km 以内で最も近い掲載地点を使い、潮位表基準面からの高さ（cm）を示す。釣行画面では当日と前後7日分を日ごとに閲覧できる。 |
| 月齢・潮名 | 月と太陽の黄経差の簡略計算。月齢は撮影時刻の値、潮名は日本時間0時の黄経差を[日本水路協会の区分](https://www.mirc.jha.or.jp/online/w/w-tide/knowledge/SN-det.html)で分類した概算。潮名は区分の境界付近で異なる場合がある。 |

Open-Meteo のデータは [CC BY 4.0](https://open-meteo.com/en/license) で、各値に提供元を表示する。海面水温のモデル提供元は Météo-France。気象庁のデータは[気象庁ウェブサイトの利用規約](https://www.jma.go.jp/jma/kishou/info/coment.html)に従う。API の運用条件はそれぞれの提供元で確認する。

環境情報の取得時に地点の緯度・経度を小数2桁（約1km）に丸め、撮影日を Open-Meteo に送る。気象庁への取得リクエストには掲載地点コードと年を使う。写真本体は端末内の釣果記録に使う。
