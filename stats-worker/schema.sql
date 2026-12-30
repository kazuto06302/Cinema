-- Cinema の利用データ。1行 = 1回の起動(同じ人の、同じ1分の中の再起動は、1回と数える)
CREATE TABLE IF NOT EXISTS launches (
    minute      INTEGER NOT NULL,   -- 起動した時刻(UTC。1970年からの分数)
    uuid        TEXT    NOT NULL,   -- Minecraft のアカウントの UUID
    mod_version TEXT    NOT NULL,
    country     TEXT    NOT NULL,   -- 2文字の国コード。分からなければ XX
    PRIMARY KEY (minute, uuid)
) WITHOUT ROWID;
