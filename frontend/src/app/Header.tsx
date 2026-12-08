import { cn } from 'cn'
import { Monitor, Moon, Sun } from 'lucide-react'
import { useState } from 'react'
import { NavLink } from 'react-router'
import { Button } from '@/components/ui/button'
import {
  DropdownMenu,
  DropdownMenuContent,
  DropdownMenuRadioGroup,
  DropdownMenuRadioItem,
  DropdownMenuTrigger,
} from '@/components/ui/dropdown-menu'
import { UploadIndicator } from '@/features/upload/UploadIndicator'
import { useI18n } from '@/i18n'
import { applyTheme, initialTheme, type Theme, themes } from './preferences'

/** `wide` la alinea con las pantallas que usan todo el ancho. */
export function Header({ wide }: { wide: boolean }) {
  const { t } = useI18n()
  return (
    <header className="border-b bg-card">
      <div
        className={cn(
          'mx-auto flex flex-wrap items-center gap-x-2 px-4 sm:flex-nowrap sm:gap-x-8 sm:px-6',
          wide ? 'max-w-[110rem]' : 'max-w-6xl',
        )}
      >
        <span className="type-title flex h-14 items-center sm:text-lg">{t('app.name')}</span>
        <div className="ml-auto flex items-center sm:order-last sm:gap-2">
          <LanguageSwitch />
          <ThemeMenu />
        </div>
        <nav aria-label={t('nav.label')} className="-mx-3 flex w-full min-w-0 sm:w-auto sm:grow">
          <HeaderLink to="/">{t('nav.upload')}</HeaderLink>
          <HeaderLink to="/documents">{t('nav.documents')}</HeaderLink>
          <UploadIndicator />
        </nav>
      </div>
    </header>
  )
}

function HeaderLink({ to, children }: { to: string; children: string }) {
  return (
    <NavLink
      to={to}
      className={({ isActive }) =>
        cn(
          'flex h-11 items-center border-y-2 border-t-transparent px-3 -outline-offset-2 sm:h-14',
          isActive
            ? 'border-b-primary font-[600] text-foreground'
            : 'border-b-transparent text-muted-foreground hover:text-foreground',
        )
      }
    >
      {children}
    </NavLink>
  )
}

const languages = [
  { language: 'es', short: 'ES', name: 'Español (ES)' },
  { language: 'en', short: 'EN', name: 'English (EN)' },
] as const

function LanguageSwitch() {
  const { language: current, setLanguage, t } = useI18n()
  return (
    <div role="group" aria-label={t('language.label')} className="flex">
      {languages.map(({ language, short, name }) => (
        <button
          key={language}
          type="button"
          lang={language}
          aria-label={name}
          aria-pressed={language === current}
          onClick={() => setLanguage(language)}
          className="group flex h-11 min-w-11 cursor-pointer items-center justify-center rounded-md text-sm font-[550] text-muted-foreground -outline-offset-2 hover:text-foreground aria-pressed:text-foreground"
        >
          <span className="rounded-md px-2.5 py-1.5 group-aria-pressed:bg-muted">{short}</span>
        </button>
      ))}
    </div>
  )
}

const themeIcons = { system: Monitor, light: Sun, dark: Moon }

function ThemeMenu() {
  const { t } = useI18n()
  const [theme, setTheme] = useState(initialTheme)
  const Icon = themeIcons[theme]

  function choose(next: Theme) {
    applyTheme(next)
    setTheme(next)
  }

  return (
    <DropdownMenu>
      <DropdownMenuTrigger
        render={<Button variant="ghost" size="icon" aria-label={t('theme.label', { theme: t(`theme.${theme}`) })} />}
      >
        <Icon aria-hidden />
      </DropdownMenuTrigger>
      <DropdownMenuContent>
        <DropdownMenuRadioGroup value={theme} onValueChange={choose}>
          {themes.map((option) => {
            const OptionIcon = themeIcons[option]
            return (
              <DropdownMenuRadioItem key={option} value={option} closeOnClick>
                <OptionIcon aria-hidden />
                {t(`theme.${option}`)}
              </DropdownMenuRadioItem>
            )
          })}
        </DropdownMenuRadioGroup>
      </DropdownMenuContent>
    </DropdownMenu>
  )
}
