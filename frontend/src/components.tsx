import { useEffect, useState } from 'react'
import { fileBlobUrl } from './lib/api'

export function AuthImg({ fileId, alt, className, onClick }: { fileId: string; alt: string; className?: string; onClick?: () => void }) {
  const [src, setSrc] = useState<string>()
  const [failed, setFailed] = useState(false)
  useEffect(() => {
    let live = true
    setFailed(false)
    fileBlobUrl(fileId).then((u) => live && setSrc(u), () => live && setFailed(true))
    return () => { live = false }
  }, [fileId])
  if (failed) return <span className="muted">[image unavailable]</span>
  if (!src) return <span className="img-ph" />
  return <img src={src} alt={alt} className={className} onClick={onClick} />
}

export function Avatar({ name, fileId, size = 28 }: { name: string; fileId?: string | null; size?: number }) {
  const style = { width: size, height: size, fontSize: size * 0.45 }
  if (fileId) return <span className="avatar" style={style}><AuthImg fileId={fileId} alt={name} /></span>
  return <span className="avatar initials" style={style}>{(name || '?').trim().charAt(0).toUpperCase()}</span>
}

export function formatSize(n: number) {
  if (n < 1024) return `${n} B`
  if (n < 1024 * 1024) return `${(n / 1024).toFixed(1)} KB`
  return `${(n / 1024 / 1024).toFixed(1)} MB`
}
