import { StrictMode } from 'react'
import { createRoot } from 'react-dom/client'
import { App } from './App'
import './styles.css'

// The Back button can bring back an old copy of the page, which still waits for the login it left for
addEventListener('pageshow', (event) => {
  if (event.persisted) {
    location.reload()
  }
})

createRoot(document.getElementById('root')!).render(
  <StrictMode>
    <App />
  </StrictMode>,
)
