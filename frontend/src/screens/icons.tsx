const GOLD = <linearGradient id="icon-gold" x2="0" y2="1"><stop stopColor="#FFF0AE" /><stop offset=".45" stopColor="#F4BF3D" /><stop offset="1" stopColor="#B87409" /></linearGradient>

export function Horseshoe() {
  return (
    <svg viewBox="0 0 48 48" aria-hidden="true">
      <defs><linearGradient id="shoe" x2="0" y2="1"><stop stopColor="#F5FAFF" /><stop offset="1" stopColor="#8FA6C2" /></linearGradient></defs>
      <path d="M12 41 Q3 27 8 17 Q13 6 24 6 Q35 6 40 17 Q45 27 36 41 L28 38 Q35 27 32 20 Q29 14 24 14 Q19 14 16 20 Q13 27 20 38Z" fill="url(#shoe)" stroke="#4E6480" strokeWidth="1.5" strokeLinejoin="round" />
      <g fill="#4E6480"><circle cx="12" cy="20" r="1.7" /><circle cx="36" cy="20" r="1.7" /><circle cx="12" cy="29" r="1.7" /><circle cx="36" cy="29" r="1.7" /><circle cx="17" cy="12" r="1.7" /><circle cx="31" cy="12" r="1.7" /></g>
    </svg>
  )
}

export function Shield() {
  return (
    <svg viewBox="0 0 48 48" aria-hidden="true">
      <defs>{GOLD}<linearGradient id="shield-face" x2="0" y2="1"><stop stopColor="#5FB1FF" /><stop offset="1" stopColor="#1558C0" /></linearGradient></defs>
      <path d="M24 3 L42 9 V23 Q42 38 24 46 Q6 38 6 23 V9Z" fill="url(#icon-gold)" stroke="#8A5509" strokeWidth="1.2" strokeLinejoin="round" />
      <path d="M24 8.5 L37.5 13 V23 Q37.5 34.5 24 40.5 Q10.500 34.5 10.500 23 V13Z" fill="url(#shield-face)" />
      <path d="M15 24 L24 16 L33 24 V29.500 L24 21.500 L15 29.500Z M17 33 L24 26.500 L31 33 V37 L24 31 L17 37Z" fill="#fff" />
    </svg>
  )
}

export function Padlock() {
  return (
    <svg viewBox="0 0 48 48" aria-hidden="true">
      <defs>{GOLD}</defs>
      <path d="M14 23 V16 Q14 6 24 6 Q34 6 34 16 V23" fill="none" stroke="#3F5068" strokeWidth="8" />
      <path d="M14 23 V16 Q14 6 24 6 Q34 6 34 16 V23" fill="none" stroke="#DDE7F2" strokeWidth="4.500" />
      <rect x="8" y="21" width="32" height="23" rx="5" fill="url(#icon-gold)" stroke="#8A5509" strokeWidth="1.2" />
      <path d="M24 28 a3.500 3.500 0 0 1 2 6.300 V39 h-4 V34.300 A3.500 3.500 0 0 1 24 28Z" fill="#5B3A08" />
    </svg>
  )
}

export function Flag() {
  return (
    <svg viewBox="0 0 48 48" aria-hidden="true">
      <defs><linearGradient id="flag-face" x2="0" y2="1"><stop stopColor="#FFA45C" /><stop offset="1" stopColor="#D9541C" /></linearGradient></defs>
      <rect x="9" y="4" width="5" height="41" rx="2.500" fill="#F0D9A8" />
      <path d="M14 7 H42 L35 17 L42 27 H14Z" fill="url(#flag-face)" />
    </svg>
  )
}

export function Person() {
  return <svg viewBox="0 0 48 48" aria-hidden="true"><circle cx="24" cy="15" r="9.500" fill="#fff" /><path d="M6 43 Q7 28 24 28 Q41 28 42 43Z" fill="#fff" /></svg>
}

export function Book() {
  return <svg viewBox="0 0 48 48" aria-hidden="true"><path d="M24 12 Q15 5 4 8 V39 Q15 36 24 42 Q33 36 44 39 V8 Q33 5 24 12 V41" fill="none" stroke="#fff" strokeWidth="5" strokeLinecap="round" strokeLinejoin="round" /></svg>
}

export function Door() {
  return <svg viewBox="0 0 48 48" aria-hidden="true"><path d="M27 8 H10 V40 H27 M20 24 H41 M33 15 L42 24 L33 33" fill="none" stroke="#fff" strokeWidth="6" strokeLinecap="round" strokeLinejoin="round" /></svg>
}

export function Star() {
  return (
    <svg viewBox="0 0 24 24" aria-hidden="true">
      <defs>{GOLD}</defs>
      <path d="M12 1.800l3.100 6.600 7.200.900-5.300 5 1.400 7.100L12 17.900l-6.400 3.500L7 14.300l-5.300-5 7.200-.900z" fill="url(#icon-gold)" stroke="#8A5509" strokeWidth="1" strokeLinejoin="round" />
    </svg>
  )
}

/** For cards that lead to something locked. */
export function Lock() {
  return (
    <svg className="lock" viewBox="0 0 24 24" width="20" height="20" aria-hidden="true">
      <path d="M7 11 V8 a5 5 0 0 1 10 0 V11" fill="none" />
      <rect x="4" y="11" width="16" height="11" rx="3" />
    </svg>
  )
}
