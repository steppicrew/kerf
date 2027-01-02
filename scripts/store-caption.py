#!/usr/bin/env python3
"""Writes a short caption onto a framed store screenshot (scripts/store-frame.sh).

White bold text on an orange sticker, a little askew, with a soft shadow, at the start of the
upper part of the video: one line if it fits at a readable size, else two. Captions live
here, per scene and listing.

    ./scripts/store-caption.py <locale> <scene> file.png
"""

import os
import subprocess
import sys

from PIL import Image, ImageDraw, ImageFilter, ImageFont

# Centre of the caption: the upper part of the demo film (1080x2034), above sheets and dialogs.
CENTRE_Y = int(os.environ.get("CAPTION_Y", "390"))
MARGIN = 70
PAD_X, PAD_Y = 36, 22
RADIUS = 34
TILT = 2.5  # degrees
ORANGE = (245, 124, 0, 255)  # the Kerf Pro ribbon's

CAPTIONS: dict[str, dict[str, str]] = {
    "tour": {
        "en-US": "A short tour shows you around",
        "de-DE": "Eine kurze Tour zeigt dir alles",
        "es-ES": "Una breve guía te lo enseña todo",
        "es-419": "Una breve guía te lo muestra todo",
        "fr-FR": "Une courte visite vous guide",
        "it-IT": "Un breve tour ti mostra tutto",
        "pt-BR": "Um tour rápido mostra tudo",
        "nl-NL": "Een korte rondleiding laat alles zien",
        "pl-PL": "Krótka prezentacja pokaże wszystko",
        "tr-TR": "Kısa bir tur her şeyi gösterir",
        "ru-RU": "Короткий тур покажет всё",
        "ja-JP": "短いツアーで使い方を紹介",
        "ko-KR": "짧은 둘러보기로 사용법 안내",
        "zh-CN": "简短导览，快速上手",
        "zh-TW": "簡短導覽，快速上手",
        "hi-IN": "छोटा टूर सब कुछ दिखाता है",
        "id": "Tur singkat menunjukkan semuanya",
        "ar": "جولة قصيرة تعرّفك على كل شيء",
    },
    "trim": {
        "en-US": "Trim start and end – free, no length limit",
        "de-DE": "Anfang und Ende kürzen – kostenlos, ohne Längenlimit",
        "es-ES": "Recorta inicio y final: gratis, sin límite de duración",
        "es-419": "Recorta inicio y final: gratis, sin límite de duración",
        "fr-FR": "Coupez début et fin – gratuit, sans limite de durée",
        "it-IT": "Taglia inizio e fine – gratis, senza limiti di durata",
        "pt-BR": "Corte início e fim – grátis, sem limite de duração",
        "nl-NL": "Begin en eind inkorten – gratis, zonder lengtelimiet",
        "pl-PL": "Przytnij początek i koniec – za darmo, bez limitu długości",
        "tr-TR": "Başı ve sonu kırpın – ücretsiz, süre sınırı yok",
        "ru-RU": "Обрезка начала и конца – бесплатно, без ограничений",
        "ja-JP": "最初と最後をカット – 無料、長さの制限なし",
        "ko-KR": "앞뒤 자르기 – 무료, 길이 제한 없음",
        "zh-CN": "裁剪开头和结尾——免费，不限时长",
        "zh-TW": "修剪開頭和結尾——免費，不限長度",
        "hi-IN": "शुरुआत और अंत काटें – मुफ़्त, कोई सीमा नहीं",
        "id": "Pangkas awal dan akhir – gratis, tanpa batas durasi",
        "ar": "قصّ البداية والنهاية، مجانًا وبلا حد للطول",
    },
    "saved": {
        "en-US": "Saved in seconds, without quality loss",
        "de-DE": "In Sekunden gespeichert, ohne Qualitätsverlust",
        "es-ES": "Guardado en segundos, sin pérdida de calidad",
        "es-419": "Guardado en segundos, sin pérdida de calidad",
        "fr-FR": "Enregistré en quelques secondes, sans perte",
        "it-IT": "Salvato in pochi secondi, senza perdita di qualità",
        "pt-BR": "Salvo em segundos, sem perda de qualidade",
        "nl-NL": "In seconden opgeslagen, zonder kwaliteitsverlies",
        "pl-PL": "Zapisane w kilka sekund, bez utraty jakości",
        "tr-TR": "Saniyeler içinde kaydedilir, kalite kaybı olmadan",
        "ru-RU": "Сохранение за секунды, без потери качества",
        "ja-JP": "数秒で保存、画質の劣化なし",
        "ko-KR": "몇 초 만에 저장, 화질 손실 없음",
        "zh-CN": "几秒钟保存，画质无损",
        "zh-TW": "幾秒鐘儲存，畫質無損",
        "hi-IN": "सेकंडों में सेव, क्वालिटी में कोई कमी नहीं",
        "id": "Tersimpan dalam hitungan detik, tanpa penurunan kualitas",
        "ar": "حفظ في ثوانٍ دون فقدان الجودة",
    },
    "remove": {
        "en-US": "Remove as many parts as you like",
        "de-DE": "Beliebig viele Teile entfernen",
        "es-ES": "Quita tantas partes como quieras",
        "es-419": "Quita tantas partes como quieras",
        "fr-FR": "Supprimez autant de parties que vous voulez",
        "it-IT": "Rimuovi tutte le parti che vuoi",
        "pt-BR": "Remova quantas partes quiser",
        "nl-NL": "Verwijder zoveel delen als je wilt",
        "pl-PL": "Usuń dowolnie wiele fragmentów",
        "tr-TR": "İstediğiniz kadar bölüm kaldırın",
        "ru-RU": "Удаляйте сколько угодно фрагментов",
        "ja-JP": "好きなだけ部分を削除",
        "ko-KR": "원하는 만큼 구간 삭제",
        "zh-CN": "随意删除多个片段",
        "zh-TW": "隨意移除多個片段",
        "hi-IN": "जितने चाहें उतने हिस्से हटाएँ",
        "id": "Hapus bagian sebanyak yang Anda mau",
        "ar": "أزل أي عدد من الأجزاء",
    },
    "metadata": {
        "en-US": "Turn videos, change the date, remove the location",
        "de-DE": "Videos drehen, Datum ändern, Aufnahmeort entfernen",
        "es-ES": "Gira vídeos, cambia la fecha, quita la ubicación",
        "es-419": "Gira videos, cambia la fecha, quita la ubicación",
        "fr-FR": "Tournez, changez la date, supprimez la position",
        "it-IT": "Ruota i video, cambia la data, rimuovi la posizione",
        "pt-BR": "Gire vídeos, mude a data, remova a localização",
        "nl-NL": "Video’s draaien, datum wijzigen, locatie verwijderen",
        "pl-PL": "Obróć film, zmień datę, usuń lokalizację",
        "tr-TR": "Videoyu döndürün, tarihi değiştirin, konumu kaldırın",
        "ru-RU": "Поверните видео, смените дату, удалите геопозицию",
        "ja-JP": "回転、日付の変更、位置情報の削除",
        "ko-KR": "회전, 날짜 변경, 위치 삭제",
        "zh-CN": "旋转视频、更改日期、移除位置信息",
        "zh-TW": "旋轉影片、變更日期、移除位置資訊",
        "hi-IN": "वीडियो घुमाएँ, तारीख़ बदलें, जगह हटाएँ",
        "id": "Putar video, ubah tanggal, hapus lokasi",
        "ar": "دوّر الفيديو وغيّر التاريخ وأزل الموقع",
    },
    "smartcut": {
        "en-US": "Smart cut: any frame – only the start is re-encoded",
        "de-DE": "Smart Cut: jedes Bild – nur der Anfang wird neu kodiert",
        "es-ES": "Corte inteligente: cualquier fotograma, solo se recodifica el inicio",
        "es-419": "Corte inteligente: cualquier fotograma, solo se recodifica el inicio",
        "fr-FR": "Coupe intelligente : seul le début est réencodé",
        "it-IT": "Taglio intelligente: solo l’inizio viene ricodificato",
        "pt-BR": "Corte inteligente: só o início é recodificado",
        "nl-NL": "Slim knippen: elk beeld, alleen het begin wordt hercodeerd",
        "pl-PL": "Inteligentne cięcie: rekodowany jest tylko początek",
        "tr-TR": "Akıllı kesim: her kare, yalnızca başlangıç yeniden kodlanır",
        "ru-RU": "Умная обрезка: перекодируется только начало",
        "ja-JP": "スマートカット：どのフレームからでも、先頭だけ再エンコード",
        "ko-KR": "스마트 컷: 어느 프레임이든, 시작 부분만 재인코딩",
        "zh-CN": "智能剪切：任意帧开始，仅重新编码开头",
        "zh-TW": "智慧剪輯：任何影格開始，僅重新編碼開頭",
        "hi-IN": "स्मार्ट कट: किसी भी फ़्रेम से, सिर्फ़ शुरुआत री-एनकोड",
        "id": "Potong pintar: frame mana pun, hanya awalnya di-encode ulang",
        "ar": "القص الذكي: من أي إطار، ويُعاد ترميز البداية فقط",
    },
    "join": {
        "en-US": "Join videos and cut them as one",
        "de-DE": "Videos verbinden und wie eines schneiden",
        "es-ES": "Une vídeos y córtalos como uno solo",
        "es-419": "Une videos y córtalos como uno solo",
        "fr-FR": "Assemblez des vidéos, coupez-les d’un bloc",
        "it-IT": "Unisci video e tagliali come uno solo",
        "pt-BR": "Junte vídeos e corte como um só",
        "nl-NL": "Video’s samenvoegen en als één knippen",
        "pl-PL": "Łącz filmy i tnij je jak jeden",
        "tr-TR": "Videoları birleştirip tek video gibi kesin",
        "ru-RU": "Объединяйте видео и режьте как одно",
        "ja-JP": "動画をつなげて1本としてカット",
        "ko-KR": "동영상을 합쳐 하나처럼 자르기",
        "zh-CN": "合并视频，当作一个剪辑",
        "zh-TW": "合併影片，當作一支剪輯",
        "hi-IN": "वीडियो जोड़ें और एक की तरह काटें",
        "id": "Gabungkan video dan potong sebagai satu",
        "ar": "ادمج الفيديوهات وقصّها كفيديو واحد",
    },
    "tracks": {
        "en-US": "Choose which audio tracks and subtitles to keep",
        "de-DE": "Wählen, welche Tonspuren und Untertitel bleiben",
        "es-ES": "Elige qué pistas de audio y subtítulos conservar",
        "es-419": "Elige qué pistas de audio y subtítulos conservar",
        "fr-FR": "Choisissez les pistes audio et sous-titres à garder",
        "it-IT": "Scegli quali tracce audio e sottotitoli tenere",
        "pt-BR": "Escolha quais faixas de áudio e legendas manter",
        "nl-NL": "Kies welke audiosporen en ondertitels blijven",
        "pl-PL": "Wybierz ścieżki audio i napisy do zachowania",
        "tr-TR": "Hangi ses parçalarının ve altyazıların kalacağını seçin",
        "ru-RU": "Выберите звуковые дорожки и субтитры",
        "ja-JP": "残す音声トラックと字幕を選択",
        "ko-KR": "남길 오디오 트랙과 자막 선택",
        "zh-CN": "选择保留的音轨和字幕",
        "zh-TW": "選擇保留的音軌和字幕",
        "hi-IN": "कौन से ऑडियो ट्रैक और सबटाइटल रखें, चुनें",
        "id": "Pilih trek audio dan subtitel yang disimpan",
        "ar": "اختر مسارات الصوت والترجمة التي تبقى",
    },
}

FONTS: dict[str, str] = {
    "ja-JP": "Noto Sans CJK JP",
    "ko-KR": "Noto Sans CJK KR",
    "zh-CN": "Noto Sans CJK SC",
    "zh-TW": "Noto Sans CJK TC",
    "hi-IN": "Noto Sans Devanagari",
    "ar": "Noto Sans Arabic",
}
DEFAULT_FONT = "Noto Sans"


def font(family: str, size: int) -> ImageFont.FreeTypeFont:
    found = subprocess.run(["fc-match", "-f", "%{file}\t%{index}", f"{family}:bold"], capture_output=True, text=True, check=True)
    file, index = found.stdout.split("\t")
    return ImageFont.truetype(file, size, index=int(index))


def layout(family: str, text: str, width: int) -> tuple[ImageFont.FreeTypeFont, list[str]]:
    """One line at up to 60 px if that stays at 46 px or more, else two lines balanced by length."""
    size = 60
    while size > 46 and font(family, size).getlength(text) > width:
        size -= 1
    if font(family, size).getlength(text) <= width:
        return font(family, size), [text]
    words = text.split()
    if len(words) < 2:  # CJK: split by characters
        half = len(text) // 2
        lines = [text[:half], text[half:]]
    else:
        cut = min(range(1, len(words)), key=lambda i: abs(len(" ".join(words[:i])) - len(" ".join(words[i:]))))
        lines = [" ".join(words[:cut]), " ".join(words[cut:])]
    size = 58
    while size > 34 and max(font(family, size).getlength(line) for line in lines) > width:
        size -= 1
    return font(family, size), lines


def soft_shadow(shape: Image.Image, blur: int = 12, alpha: int = 130) -> Image.Image:
    out = Image.new("RGBA", (shape.width + 4 * blur, shape.height + 4 * blur), (0, 0, 0, 0))
    mask = Image.new("L", out.size, 0)
    mask.paste(shape.split()[3].point(lambda v: alpha if v else 0), (2 * blur, 2 * blur))
    out.putalpha(mask.filter(ImageFilter.GaussianBlur(blur)))
    return out


def main(locale: str, scene: str, path: str) -> None:
    text = CAPTIONS[scene][locale]
    family = FONTS.get(locale, DEFAULT_FONT)
    rtl = locale == "ar"
    img = Image.open(path).convert("RGBA")
    f, lines = layout(family, text, img.width - 2 * (MARGIN + PAD_X))
    step = int(f.size * 1.25)
    w = int(max(f.getlength(line) for line in lines)) + 2 * PAD_X
    h = step * len(lines) + 2 * PAD_Y - int(f.size * 0.25)
    card = Image.new("RGBA", (w, h), (0, 0, 0, 0))
    d = ImageDraw.Draw(card)
    d.rounded_rectangle((0, 0, w - 1, h - 1), RADIUS, fill=ORANGE)
    for i, line in enumerate(lines):
        d.text((PAD_X if not rtl else w - PAD_X, PAD_Y + step * i + int(f.size * 0.5)), line, font=f, fill="white",
               anchor="lm" if not rtl else "rm", direction="rtl" if rtl else None)
    # A little askew, like a sticker; tilted the other way where the layout runs right to left.
    card = card.rotate(TILT if not rtl else -TILT, resample=Image.Resampling.BICUBIC, expand=True)
    x = MARGIN if not rtl else img.width - MARGIN - card.width
    y = CENTRE_Y - card.height // 2
    img.alpha_composite(soft_shadow(card), (x - 24 + 4, y - 24 + 10))
    img.alpha_composite(card, (x, y))
    img.convert("RGB").save(path)


if __name__ == "__main__":
    main(sys.argv[1], sys.argv[2], sys.argv[3])
