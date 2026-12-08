// Point every download button at the newest release's APK. Falls back to the
// releases/latest page when the API is unreachable or rate-limited.
const REPO = 'aiyu-ayaan/Findex'

async function latestApk() {
  const res = await fetch(`https://api.github.com/repos/${REPO}/releases?per_page=10`)
  if (!res.ok) throw new Error(res.status)
  const releases = (await res.json()).filter((r) => !r.draft)
  const release = releases.find((r) => !r.prerelease) ?? releases[0]
  const apk = release?.assets.find((a) => a.name.endsWith('.apk'))
  if (!apk) throw new Error('no apk')
  return { url: apk.browser_download_url, tag: release.tag_name, size: apk.size, pre: release.prerelease }
}

latestApk()
  .then(({ url, tag, size, pre }) => {
    const mb = (size / 1048576).toFixed(1)
    document.querySelectorAll('[data-download]').forEach((a) => { a.href = url })
    document.querySelectorAll('[data-download-label]').forEach((s) => { s.textContent = `Download ${tag}` })
    document.querySelectorAll('[data-version]').forEach((s) => { s.textContent = `${tag}${pre ? ' preview' : ''} is out` })
    document.querySelectorAll('[data-meta]').forEach((p) => { p.textContent = `${tag} · ${mb} MB · Android 8.0 and newer` })
  })
  .catch(() => {})

// Screenshot rail buttons scroll by one card.
const rail = document.getElementById('rail')
document.querySelectorAll('[data-rail]').forEach((b) => b.addEventListener('click', () => {
  const step = rail.querySelector('figure').offsetWidth + 24
  rail.scrollBy({ left: step * Number(b.dataset.rail), behavior: matchMedia('(prefers-reduced-motion: reduce)').matches ? 'auto' : 'smooth' })
}))

// Fade sections in once.
const io = new IntersectionObserver((entries) => entries.forEach((e) => {
  if (e.isIntersecting) { e.target.classList.add('in'); io.unobserve(e.target) }
}), { threshold: 0.12 })
document.querySelectorAll('.reveal').forEach((el) => io.observe(el))
