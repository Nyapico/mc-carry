# DomCarry 0.1.2

運営が指定したプレイヤーを、素手の右クリックで誰でも抱っこできるプラグインです。
抱っこする側は立っていても、GSit で座っていても使えます。

## 前提

- Paper / Purpur 1.21.8、Java 21。
- LuckPerms 必須（API の確認対象: LuckPerms-Bukkit 5.5.53）。
- GSit は任意（API・イベント優先度の確認対象: GSit 3.5.1）。座り判定に使います。
- PacketEvents は任意（API の確認対象: packetevents-spigot 2.12.2）。抱っこ中の腕の演出に使います。
- Paper、Adventure、LuckPerms、GSit、PacketEvents はコンパイル時のみ参照し、生成 JAR に同梱しません。
- Folia は対象外です。追従・状態管理はメインスレッドの共通タスクで毎 tick 実行します。

## 使い方

1. 運営が `/dakko allow <名前>` で抱っこされてよい人を指定します。LuckPerms に記録済みの名前が必要です。
2. メインハンドを素手にして、その人を右クリックすると抱っこします。
3. 同じ相手をもう一度素手で右クリックするか `/dakko drop` で降ろせます。抱っこされている人はしゃがむと降りられます。

対象が乗り物に乗っている場合、相手も抱っこ中の場合、自分が抱っこされている場合、すでに別の人を抱っこ中の場合は開始できません。
自分自身、距離超過、別ワールド、死亡中・スペクテイターの相手にも使えません。
抱っこする側が GSit の座席などに乗っていることは許可します。

対象への素手の右クリックは `PlayerInteractAtEntityEvent` の HIGH で取り消します。
GSit PlayerSit の HIGHEST / ignoreCancelled=true より先に取り消すことで干渉を避けます。
同じクリックの `PlayerInteractEntityEvent` も条件が合えば取り消しますが、抱っこの開始・終了は再実行しません。
手にアイテムがある場合や、必要な権限がない場合はイベントに介入しません。

透明な空の ItemDisplay に相手を乗せ、抱っこする側の体の向きに追従させます。
両者の `Attribute.SCALE` を毎 tick 読み、相手の体の中心が抱える点に合う位置へ追従させます。属性がない場合は 1.0 として扱います。
相手の視点・向きは固定しません。降車時も相手自身の yaw / pitch を引き継ぎます。
降車先は抱っこする側の位置の少し上です。足元と頭上が塞がっていれば最大 4 ブロック上まで探します。
すべて塞がっている場合は元の降車先へ戻します。他プラグインが teleport を取り消した場合はログへ記録します。

どちらかの退出・死亡・ワールド移動・スペクテイターへの変更、抱っこする側の外部 teleport（別ワールドか 4 ブロックを超える移動）で終了します。
GSit は座っている人を小さく teleport し直すので、近くへの移動では降ろしません。
乗客自身が外部 teleport した場合も終了し、その移動先を尊重します。
対象の `domcarry.carriable` は 20 tick ごとに確認し、失われた場合は降ろします。
プラグイン無効化時にも全員降ろします。起動時と `EntitiesLoadEvent` で、タグ `domcarry_mount` または PDC `domcarry:mount` の残存 ItemDisplay を削除します。
乗り物は `persistent=false` です。

PacketEvents が有効で `arm-pose: true` の場合、周囲の人には抱っこする側が両腕を前に出しているように見せます。
装填済みクロスボウの装備パケットを送り、`item_model: minecraft:air` でアイテム自体は見えなくします。
本人の画面と実際の持ち物は変えません。抱っこ中のメインハンド更新も見た目だけ差し替え、終了時・プラグイン無効化時は現在の本当のメインハンドへ戻します。
統合版の客には普通のクロスボウに見えることがあります。気になる場合は `arm-pose: false` にしてください。
PacketEvents がない場合や `arm-pose: false` の場合、この演出は行いません。

## 権限・コマンド

| 権限 | 既定 | 用途 |
| --- | --- | --- |
| `domcarry.use` | true | 抱っこする、`/dakko` を使う |
| `domcarry.carriable` | false | 抱っこされてよい人。op にも自動付与しない |
| `domcarry.admin` | op | allow / deny / list を使う |

`/dakko` 自体の登録権限は `domcarry.use` です。管理サブコマンドには加えて `domcarry.admin` が必要です。

| コマンド | 動作 |
| --- | --- |
| `/dakko allow <名前>` | LuckPerms のユーザーに、コンテキスト・期限のない `domcarry.carriable=true` を追加 |
| `/dakko deny <名前>` | 上記の直接付与ノードを削除し、このサーバーで抱っこ中なら降ろす |
| `/dakko list` | 保存済みの有効期限内の true ノードを持つユーザーを名前順で表示。名前不明は UUID |
| `/dakko drop` | 自分が抱っこ中の人を降ろす。プレイヤー専用 |

サブコマンドを補完します。`allow` の名前候補にはオンラインのプレイヤーを表示します。
管理コマンドはコンソールからも利用できます。
LuckPerms の検索・保存・名前解決は非同期で行い、降車や通知はメインスレッドへ戻します。

allow は全サーバー共通のコンテキストなしノードを保存します。複数サーバーへ共有するには LuckPerms 側の共通ストレージと同期設定が必要です。
deny はグループ由来・ワイルドカード・別コンテキストの権限までは削除しません。それらで権限が残る場合は LuckPerms 側で解除してください。
list はユーザーへの直接付与を検索するため、グループからの継承だけで許可された人は含みません。

## config.yml

初回起動時に `plugins/DomCarry/config.yml` を作成します。

```yaml
max-distance: 4.0
hold:
  forward: 0.6
  up: 1.3
  up-seated: 1.25
arm-pose: true
teleport-duration: 2
```

`max-distance` は開始可能距離です。抱っこする側の scale を cs とすると、実際の距離は `max-distance × max(cs, 1)` です。小さい側の開始可能距離は縮めません。
`hold` は相手の体の中心を抱える位置です。抱っこする側が scale 1 のときの値で、scale に比例して縮みます。
`forward` は体の向きに対する前方への距離、`up` は立っている場合の高さ、`up-seated` は GSit で座っている（または乗り物に乗っている）場合の高さです。
これらは抱っこする側の足元を基準にします。
0.1.2 では旧 `offset` は無視し、起動時に「offset は 0.1.2 で hold に変わりました」と一度警告します。既存の設定は `hold` へ変更してください。
`teleport-duration` は ItemDisplay の移動補間 tick 数（0～59）です。
距離が非正数・非有限数なら既定値を使い、hold の値が非有限数ならその項目の既定値を使います。
設定は起動時に読み込みます。変更の反映には、運営が許可したメンテナンス時の再起動が必要です。

## ビルドと配置手順

1. JDK 21 と、既存の `build.sh` が参照する Paper / Purpur API、Adventure、Guava、LuckPerms、GSit、PacketEvents の JAR を用意します。LuckPerms、GSit、PacketEvents は `libs/` の JAR を使います。
2. このディレクトリで `bash build.sh` を実行します。必要な場合は既存スクリプトの `LIBS` / `SERVER_LIBS` で依存の場所を指定できます。
3. 成果物は `dist/DomCarry-0.1.2.jar` です。`libs/` の JAR を成果物へ同梱する必要はありません。
4. 配置・停止・再起動についてそれぞれ運営の許可を得たメンテナンス時に、既存 JAR と `plugins/DomCarry/` をバックアップし、サーバーを停止して `plugins/` に成果物を配置します。
5. サーバーに LuckPerms が配置されていることを確認して起動します。必要なら GSit と PacketEvents も用意します。
6. 運営が allow した相手への右クリック、座った状態からの抱っこ、再クリック・しゃがみ・drop、deny と権限削除時の降車を実機確認します。両者の scale 変更への追従、周囲から見た腕と終了時の装備復元、本人の持ち物、対象外プレイヤーへの GSit 動作も確認します。

この実装作業では本番配置・停止・再起動は実施しません。実機での見た目や他プラグインとの組み合わせは、配置後の確認項目です。

## 実装上の注意

- 抱っこする側の scale を cs、される側を ts とすると、抱える点は足元から前へ `hold.forward × cs`、上へ `hold.up × cs`（座っている場合は `hold.up-seated × cs`）です。
- 相手の体の中心は足元から `0.9 × ts` 上として扱います。乗り物の y は `抱える点の y − 0.9 × ts + RIDE_OFFSET × ts` です。
- 乗り物から乗客の足元までの距離は、`CarryService` の `RIDE_OFFSET = 0.6` にまとめています。scale 1 では実測済みです。小さい scale でも比例するかは実機確認待ちで、現時点では ts に比例すると仮定しています。
- PacketEvents への依存は `ArmPoseHook` に閉じ込めています。偽のアイテムは起動時に一度だけ作り、パケットの処理では Bukkit API を呼びません。他の装備部位は変更しません。
- Paper 1.21.8 の GSit 3.5.1 の座席は Bukkit から乗り物に見えません（`getVehicle()` が null）。座っているかは `GSitAPI.isEntitySitting` で判定します（`GSitHook`）。
- WorldGuard は区域のメンバー以外の乗車を取り消します。自分の見えない乗り物に抱っこで乗せる瞬間だけ、`EntityMountEvent` の取り消しを HIGHEST で戻します。他の乗車には触りません。
- 既存の `config.yml` は新しい既定値で上書きされません。版を上げて既定値を変えたときは、台の config を手で直してください。
