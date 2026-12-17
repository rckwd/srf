// Logika bersama SRF V4 APK/PWA (Offline-First Mirroring, Anti-Double Scan, Filter Ekspedisi, Aturan Kolom K BATAL)
(function (root) {
  const STORAGE_KEY = "srf_scan_kirim_v46";
  const RESI_RE = new RegExp("^[A-Z0-9]{6,30}$");
  const NON_ALNUM_RE = new RegExp("[^A-Z0-9]", "g");

  const normalisasi = (raw) =>
    String(raw == null ? "" : raw)
      .toUpperCase()
      .replace(NON_ALNUM_RE, "")
      .trim();

  const valid = (resi) => RESI_RE.test(resi);

  // Aturan Kolom K Tab BATAL:
  // "SUDAH KEMBALI" -> tidak ditarik ke Scan Kirim maupun Scan Retur
  // "-"             -> HANYA ditarik ke Scan Kirim
  // "BELUM KEMBALI" / kosong -> HANYA ditarik ke Scan Retur
  function statusFisikBatal(item) {
    const f = String((item && (item.konfirmasiFisik || item.fisik)) || "")
      .trim()
      .toUpperCase();
    if (f === "SUDAH KEMBALI") return "SUDAH_KEMBALI";
    if (f === "-") return "STRIP";
    return "BELUM_KEMBALI";
  }

  function statusFisikUmum(item) {
    const f = String((item && (item.konfirmasiFisik || item.fisik)) || "")
      .trim()
      .toUpperCase();
    if (f === "SUDAH KEMBALI") return "SUDAH_KEMBALI";
    if (f === "-") return "STRIP";
    if (f === "BELUM KEMBALI" || f === "") return "BELUM_KEMBALI";
    return f;
  }

  const petaResi = (arr) => {
    const m = new Map();
    (arr || []).forEach((x) => {
      const k = normalisasi(x && x.resi);
      if (k) m.set(k, x);
    });
    return m;
  };

  function deteksiEkspedisi(infoOrRaw) {
    const cfgList = (globalThis.SRF_SCAN_CONFIG && globalThis.SRF_SCAN_CONFIG.DAFTAR_EKSPEDISI) || [];
    const kurirText = String(
      (infoOrRaw && (infoOrRaw.ekspedisi || infoOrRaw.kurir || infoOrRaw.courier || infoOrRaw.platform)) ||
      (typeof infoOrRaw === "string" ? infoOrRaw : "")
    ).toUpperCase();

    for (const item of cfgList) {
      if (item.id === "LAINNYA") continue;
      const keys = item.match || [];
      if (keys.some((k) => kurirText.includes(String(k).toUpperCase()))) {
        return item;
      }
    }
    return cfgList.find((x) => x.id === "LAINNYA") || {
      id: "LAINNYA",
      label: "Lainnya",
      tts: "Ekspedisi Lainnya"
    };
  }

  function ekspedisiAktif(infoOrRaw, S) {
    const exp = deteksiEkspedisi(infoOrRaw);
    const mapAktif = (S && S.cfg && S.cfg.ekspedisiAktif) || {};
    if (Object.prototype.hasOwnProperty.call(mapAktif, exp.id)) {
      return Boolean(mapAktif[exp.id]);
    }
    return true;
  }

  function fonetikTeks(teks) {
    let out = String(teks == null ? "" : teks);
    const rules = [
      [/\bJ\s*&\s*T\b|\bJNT\b/gi, "Je En Te"],
      [/\bJNE\b/gi, "Je En E"],
      [/\bSPX\b|\bSHOPEE\s*XPRESS\b/gi, "Es Pe Eks"],
      [/\bLEX\s*ID\b|\bLEX\b|\bLAZADA\s*EXPRESS\b/gi, "Lek Eks"],
      [/\bLION\s*PARCEL\b|\bLION\b/gi, "Lion Parcel"],
      [/\bPAXEL\b/gi, "Paxel"],
      [/\bID\s*EXPRESS\b|\bIDX\b/gi, "Ai Di Ekspres"],
      [/\bSICEPAT\b/gi, "Si Cepat"],
      [/\bANTERAJA\b/gi, "Anter Aja"],
      [/\bNINJA\b/gi, "Ninja"],
      [/\bPOS\b/gi, "Pos"]
    ];
    rules.forEach(([re, ganti]) => { out = out.replace(re, ganti); });
    return out;
  }

  // Upsert/Merge data baru ke database lokal offline (mirror Google Sheets)
  function mergeArrayByResi(oldArr, newArr) {
    const map = new Map();
    (oldArr || []).forEach((item) => {
      const k = normalisasi(item && (item.resi || item.orderId || item.idPesanan));
      if (k) map.set(k, item);
    });
    (newArr || []).forEach((item) => {
      const k = normalisasi(item && (item.resi || item.orderId || item.idPesanan));
      if (k) map.set(k, Object.assign({}, map.get(k) || {}, item));
    });
    return Array.from(map.values());
  }

  function mergeCache(oldCache, incoming) {
    const c = oldCache || {};
    const j = incoming || {};
    return {
      dicetak: mergeArrayByResi(c.dicetak, j.dicetak),
      batal: mergeArrayByResi(c.batal, j.batal),
      gagal: mergeArrayByResi(c.gagal, j.gagal),
      returPembeli: mergeArrayByResi(c.returPembeli, j.returPembeli),
      keluarHariIni: mergeArrayByResi(c.keluarHariIni, j.keluarHariIni),
      belumDicetak: mergeArrayByResi(c.belumDicetak, j.belumDicetak),
      transit: mergeArrayByResi(c.transit, j.transit),
      terkirim: mergeArrayByResi(c.terkirim, j.terkirim),
      selesai: mergeArrayByResi(c.selesai, j.selesai),
      paket: mergeArrayByResi(c.paket, j.paket),
      hariIni: j.hariIni || c.hariIni || { print: 0, keluar: 0, batal: 0, retur: 0 },
      waktu: Date.now()
    };
  }

  function batalUntukScanKirim(S) {
    return ((S && S.cache && S.cache.batal) || [])
      .filter((x) => ekspedisiAktif(x, S))
      .filter((x) => statusFisikBatal(x) === "STRIP");
  }

  function batalUntukScanRetur(S) {
    return ((S && S.cache && S.cache.batal) || [])
      .filter((x) => ekspedisiAktif(x, S))
      .filter((x) => statusFisikBatal(x) === "BELUM_KEMBALI");
  }

  function riwayatGabung(S) {
    const map = new Map();
    ((S.cache && S.cache.keluarHariIni) || []).forEach((x) => {
      const k = normalisasi(x && x.resi);
      if (!k) return;
      map.set(k, {
        resi: k,
        jenis: "KELUAR",
        waktu: x.waktuKeluar || "",
        tipe: "ok",
        qty: Number(x.qty) || 1,
        platform: x.platform || "",
        ekspedisi: x.ekspedisi || x.kurir || "",
        sku: x.sku || "",
        warna: x.warna || "",
        size: x.size || "",
        sumber: "SHEET"
      });
    });
    (S.riwayat || []).forEach((x) => {
      const k = normalisasi(x && x.resi);
      if (!k || x.jenis !== "KELUAR") return;
      const lama = map.get(k);
      map.set(k, Object.assign({}, lama || {}, x, {
        resi: k,
        sumber: lama ? "SHEET" : "HP"
      }));
    });
    return Array.from(map.values()).sort((a, b) =>
      String(a.waktu || "").localeCompare(String(b.waktu || ""))
    );
  }

  function sudahDiAntrean(resi, jenis, S) {
    return (S.antrean || []).some(
      (x) => normalisasi(x.resi) === resi && String(x.jenis || "").toUpperCase() === jenis
    );
  }

  function prosesKirim(resiRaw, S) {
    const resi = normalisasi(resiRaw);
    if (!valid(resi)) {
      return { tipe: "tidak-valid", catat: false, pesan: "Data tidak ditemukan", ucapan: "Data tidak ditemukan" };
    }

    // Hanya batal dengan Kolom K "-" yang aktif di Scan Kirim
    const batalMap = petaResi(batalUntukScanKirim(S));
    const dicetakMap = petaResi(S && S.cache && S.cache.dicetak);
    const keluarMap = petaResi(S && S.cache && S.cache.keluarHariIni);

    const b = batalMap.get(resi);
    if (b) {
      const exp = deteksiEkspedisi(b);
      const sudahTarik = sudahDiAntrean(resi, "TARIK_BATAL", S) ||
        (S.riwayat || []).some((x) => normalisasi(x.resi) === resi && x.tipe === "batal");
      return {
        tipe: "batal",
        catat: !sudahTarik,
        jenisKirim: "TARIK_BATAL",
        info: b,
        exp,
        pesan: "BATAL, JANGAN DIKIRIM. TARIK PAKETNYA",
        ucapan: "Batal, jangan dikirim. Tarik paketnya"
      };
    }

    const info = dicetakMap.get(resi);
    const adaServer = keluarMap.get(resi);
    const kandidatExp = info || adaServer || null;
    if (kandidatExp && !ekspedisiAktif(kandidatExp, S)) {
      const exp = deteksiEkspedisi(kandidatExp);
      return {
        tipe: "nonaktif",
        catat: false,
        info: kandidatExp,
        exp,
        pesan: `Ekspedisi ${exp.label} sedang dinonaktifkan`,
        ucapan: `Ekspedisi ${exp.tts} sedang dinonaktifkan`
      };
    }

    const adaLokal = (S.riwayat || []).find(
      (x) => normalisasi(x.resi) === resi && x.jenis === "KELUAR" && x.tipe !== "batal"
    );
    const adaAntrean = sudahDiAntrean(resi, "KELUAR", S);
    if (adaLokal || adaServer || adaAntrean) {
      return {
        tipe: "duplikat",
        catat: false,
        info: info || adaServer || null,
        waktu: (adaLokal && adaLokal.waktu) || (adaServer && adaServer.waktuKeluar) || "",
        pesan: adaServer && !adaLokal
          ? "Sudah discan keluar di HP lain / Sheet"
          : "Sudah discan keluar sebelumnya",
        ucapan: "Sudah discan keluar"
      };
    }

    if (info) {
      const qty = Number(info.qty) || 1;
      return {
        tipe: "ok",
        multiQty: qty > 1,
        qty,
        catat: true,
        jenisKirim: "KELUAR",
        info,
        pesan: qty > 1 ? `AWAS! ISI ${qty} PCS — CEK KELENGKAPAN PAKET!` : "Siap diserahkan ke kurir",
        ucapan: qty > 1 ? `Awas, isi ${qty} pcs. Cek kelengkapan paket` : ""
      };
    }

    return {
      tipe: "tidak-dikenal",
      catat: false,
      pesan: "Data tidak ditemukan",
      ucapan: "Data tidak ditemukan"
    };
  }

  function prosesRetur(resiRaw, S) {
    const resi = normalisasi(resiRaw);
    if (!valid(resi)) {
      return { tipe: "tidak-valid", catat: false, pesan: "Data tidak ditemukan", ucapan: "Data tidak ditemukan" };
    }

    const gagalMap = petaResi(S && S.cache && S.cache.gagal);
    const returMap = petaResi(S && S.cache && S.cache.returPembeli);
    // Hanya batal dengan Kolom K "BELUM KEMBALI" (atau kosong) yang aktif di Scan Retur
    const batalReturMap = petaResi(batalUntukScanRetur(S));
    const batalItem = batalReturMap.get(resi) || null;

    const info = returMap.get(resi) || gagalMap.get(resi) || batalItem || null;
    const statusAsal = returMap.has(resi)
      ? "RETUR"
      : gagalMap.has(resi)
        ? "GAGAL"
        : batalItem
          ? "BATAL"
          : "";

    if (info && !ekspedisiAktif(info, S)) {
      const exp = deteksiEkspedisi(info);
      return {
        tipe: "nonaktif",
        catat: false,
        info,
        exp,
        pesan: `Ekspedisi ${exp.label} sedang dinonaktifkan`,
        ucapan: `Ekspedisi ${exp.tts} sedang dinonaktifkan`
      };
    }

    const adaLokal = (S.riwayat || []).find(
      (x) => normalisasi(x.resi) === resi && x.jenis === "RETUR"
    );
    const adaAntrean = sudahDiAntrean(resi, "RETUR", S);
    if (adaLokal || adaAntrean) {
      return {
        tipe: "duplikat",
        catat: false,
        info: info ? Object.assign({}, info, { statusAsal }) : null,
        waktu: (adaLokal && adaLokal.waktu) || "",
        pesan: "Sudah pernah kembali",
        ucapan: "Resi sudah pernah kembali"
      };
    }

    if (info) {
      const qty = Number(info.qty) || 1;
      const isGagal = statusAsal === "GAGAL";
      const isBatal = statusAsal === "BATAL";
      const labelAsal = isGagal ? "GAGAL" : isBatal ? "BATAL" : "RETUR";
      const dasarUcapan = isGagal
        ? "Paket RTS sudah kembali, cek fisik sebelum lanjut."
        : isBatal
          ? "Paket yang dibatalkan sudah kembali, cek fisik sebelum lanjut."
          : "Paket retur sudah kembali, cek fisik sebelum lanjut.";
      return {
        tipe: "ok",
        multiQty: qty > 1,
        qty,
        catat: true,
        jenisKirim: "RETUR",
        statusAsal,
        info: Object.assign({}, info, { statusAsal }),
        pesan: qty > 1 ? `${labelAsal} • ISI ${qty} PCS — CEK FISIK` : `${labelAsal} • CEK FISIK`,
        ucapan: qty > 1 ? `${dasarUcapan} Isi ${qty} pcs.` : dasarUcapan
      };
    }

    return {
      tipe: "tidak-ditemukan",
      catat: false,
      pesan: "Data tidak ditemukan",
      ucapan: "Data tidak ditemukan"
    };
  }

  function belumDiscan(S) {
    const sudah = new Set();
    riwayatGabung(S).forEach((x) => {
      if (x.tipe !== "batal") sudah.add(normalisasi(x.resi));
    });
    (S.antrean || []).forEach((x) => {
      if (x.jenis === "KELUAR") sudah.add(normalisasi(x.resi));
    });
    return ((S.cache && S.cache.dicetak) || [])
      .filter((x) => ekspedisiAktif(x, S))
      .filter((x) => !sudah.has(normalisasi(x.resi)))
      .sort((a, b) => String(a.waktuPrint || "").localeCompare(String(b.waktuPrint || "")));
  }

  function ringkasan(S) {
    const h = (S.cache && S.cache.hariIni) || { print: 0, keluar: 0, batal: 0, retur: 0 };
    const gagalAktif = ((S.cache && S.cache.gagal) || []).filter((x) => ekspedisiAktif(x, S)).length;
    const returAktif = ((S.cache && S.cache.returPembeli) || []).filter((x) => ekspedisiAktif(x, S)).length;
    return {
      print: Number(h.print || 0),
      keluar: Number(h.keluar || 0),
      batalKirim: batalUntukScanKirim(S).length,
      batalRetur: batalUntukScanRetur(S).length,
      batal: batalUntukScanKirim(S).length,
      returHariIni: Number(h.retur || 0),
      belum: belumDiscan(S).length,
      antrean: (S.antrean || []).length,
      gagal: gagalAktif,
      retur: returAktif,
      riwayat: riwayatGabung(S).length
    };
  }

  // Helper Suara: Native APK (Beep Pro / Ringtone HP) -> fallback WebAudio
  function bunyiNative(type, mode, webFallbackPola) {
    const m = mode === "ringtone" ? "ringtone" : "pro";
    if (root.SRFNative && typeof root.SRFNative.playBeep === "function") {
      try { root.SRFNative.playBeep(type, m); return; } catch (e) {}
    }
    try {
      const AC = root.AudioContext || root.webkitAudioContext;
      if (!AC) return;
      const ctx = new AC();
      let t = ctx.currentTime;
      (webFallbackPola || [[1800, 0.09]]).forEach(([frek, dur]) => {
        const o = ctx.createOscillator(), g = ctx.createGain();
        o.frequency.value = frek; o.type = "square"; g.gain.value = 0.2;
        o.connect(g); g.connect(ctx.destination);
        o.start(t); o.stop(t + dur); t += dur + 0.05;
      });
    } catch (e) {}
  }

  function terapkanTema(tema) {
    const isLight = tema === "light";
    if (typeof document !== "undefined" && document.documentElement) {
      document.documentElement.setAttribute("data-theme", isLight ? "light" : "dark");
    }
  }

  const api = {
    STORAGE_KEY,
    normalisasi,
    valid,
    statusFisikBatal,
    statusFisikUmum,
    deteksiEkspedisi,
    ekspedisiAktif,
    fonetikTeks,
    mergeCache,
    batalUntukScanKirim,
    batalUntukScanRetur,
    prosesKirim,
    prosesRetur,
    belumDiscan,
    riwayatGabung,
    ringkasan,
    bunyiNative,
    terapkanTema
  };
  root.SRFLogic = api;
  if (typeof module !== "undefined") module.exports = api;
})(typeof window !== "undefined" ? window : globalThis);
