import { useEffect, useRef, useState } from "react";
import { fileProblem, shrinkPhoto, WHOLE } from "@/lib/photo";
import { fileErrorText } from "@/lib/inquiries";

// 문의에 붙일 사진: JPG·PNG를 한 장씩 새 JPEG로 줄인다(위치 정보도 빠짐). 안전 검사는 서버가 다시 한다.
// PDF는 서버가 쪽마다 그림으로 바꾸고 원본은 남기지 않는다. 바꾸는 서버가 켜져 있을 때만, 글 하나에 1개
type Added = { key: string; url: string | null; name?: string; blob: Blob; error?: string };
const TYPES = ["image/jpeg", "image/png"];
const PDF = "application/pdf";

type Limits = { photoMax: number; photoMaxBytes: number; pdfAllowed?: boolean; pdfPageMax?: number };

export function usePhotos({ photoMax: max, photoMaxBytes: maxBytes, pdfAllowed = false, pdfPageMax }: Limits) {
  const [photos, setPhotos] = useState<Added[]>([]);
  const [picking, setPicking] = useState(false);
  const [error, setError] = useState<string | null>(null);
  const made = useRef<string[]>([]);
  useEffect(() => {
    const list = made.current;
    return () => list.forEach((u) => URL.revokeObjectURL(u));
  }, []);

  async function prepare(f: File): Promise<Blob | string> {
    if (!TYPES.includes(f.type)) return fileErrorText("TYPE");
    if (f.size > maxBytes || fileProblem(f) === "size") return fileErrorText("TOO_LARGE");
    const r = await shrinkPhoto(f, WHOLE, { w: 2000, h: 2000 });
    return "blob" in r ? r.blob : r.problem === "size" ? fileErrorText("TOO_LARGE") : r.problem === "small" ? "This photo is too small." : fileErrorText();
  }

  return {
    accept: [...TYPES, ...(pdfAllowed ? [PDF] : [])].join(","),
    pdf: pdfAllowed ? (pdfPageMax ?? 20) : null,
    photos,
    picking,
    error,
    blobs: photos.map((p) => p.blob),
    bytes: photos.reduce((n, p) => n + p.blob.size, 0),
    add: async (files: File[]) => {
      const fits = files.slice(0, Math.max(0, max - photos.length));
      let problem = files.length > fits.length ? fileErrorText("TOO_MANY", max) : null;
      setPicking(true);
      let pdfs = photos.filter((p) => p.name).length;
      for (const f of fits) {   // 한 장씩: 휴대폰에서 여러 장을 한꺼번에 펼치면 메모리가 모자란다
        if (pdfAllowed && f.type === PDF) {
          if (pdfs > 0 || f.size > maxBytes) problem = fileErrorText(pdfs > 0 ? "PDF_TOO_MANY" : "PDF_TOO_LARGE");
          else {
            pdfs++;
            setPhotos((a) => [...a, { key: crypto.randomUUID(), url: null, name: f.name, blob: f }]);
          }
          continue;
        }
        const r = await prepare(f);
        if (typeof r === "string") {
          problem = r;
          continue;
        }
        const url = URL.createObjectURL(r);
        made.current.push(url);
        setPhotos((a) => [...a, { key: crypto.randomUUID(), url, blob: r }]);
      }
      setError(problem);
      setPicking(false);
    },
    remove: (key: string) => (setError(null), setPhotos((a) => a.filter((p) => p.key !== key))),
    /** 서버가 거절한 사진 옆에 까닭을 적는다. index가 없으면 앞의 표시를 지운다 */
    mark: (index?: number, reason?: string) => setPhotos((a) => a.map((p, i) => ({ ...p, error: i === index ? fileErrorText(reason, max) : undefined }))),
    clear: () => setPhotos([]),
  };
}
