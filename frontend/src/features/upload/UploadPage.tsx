import { cn } from 'cn'
import { CircleAlert, FileUp } from 'lucide-react'
import { type ReactNode, useEffect, useMemo, useRef, useState } from 'react'
import { MAX_FILE_SIZE_BYTES, MAX_PDF_PAGES } from '@/api/catalog'
import { PageHeading } from '@/app/PageHeading'
import { Button } from '@/components/ui/button'
import { useI18n } from '@/i18n'
import { formatSize } from '@/lib/measures'
import { singleClick } from '@/lib/singleClick'
import { type PdfState, usePdf } from '@/pdf/usePdf'
import { checkFile, type FileProblem } from './checkFile'
import { ProcessingView } from './ProcessingView'
import { Sheet } from './Sheet'
import { useUpload } from './UploadContext'
import { useFileDrop } from './useFileDrop'

/** Pantalla de subida. Con una subida en curso o terminada, la enseña en lugar de dejar elegir otro fichero. */
export function UploadPage() {
  const { upload, send } = useUpload()
  const [file, setFile] = useState<File | null>(null)
  const [problem, setProblem] = useState<FileProblem | 'several' | null>(null)
  const selection = useRef(0)
  const current = upload?.file ?? file
  const pdf = usePdf(useMemo(() => current && (() => current.arrayBuffer()), [current]))
  const content = useRef<HTMLDivElement>(null)
  useHeadingFocus(content, upload === null)

  async function choose(files: File[]) {
    const id = ++selection.current
    setFile(null)
    setProblem(null)
    const [only, ...others] = files
    if (!only || others.length > 0) {
      setProblem(only ? 'several' : null)
      return
    }
    const found = await checkFile(only)
    // Puede que entretanto se haya elegido otro.
    if (id === selection.current) {
      setProblem(found)
      setFile(found ? null : only)
    }
  }

  const over = useFileDrop(upload ? null : (files) => void choose(files))

  return (
    <div ref={content}>
      {upload ? (
        <ProcessingView key={upload.startedAt} upload={upload} pdf={pdf} />
      ) : (
        <PickView
          file={file}
          problem={problem}
          pdf={pdf}
          over={over}
          onChoose={(files) => void choose(files)}
          onProcess={() => {
            if (file) {
              send(file)
              setFile(null)
            }
          }}
        />
      )}
    </div>
  )
}

/** Al pasar de elegir a procesar, y al revés, el botón pulsado desaparece: el foco va al encabezado. */
function useHeadingFocus(content: React.RefObject<HTMLElement | null>, picking: boolean) {
  const previous = useRef(picking)
  useEffect(() => {
    if (previous.current !== picking) {
      previous.current = picking
      window.scrollTo(0, 0)
      content.current?.querySelector('h1')?.focus({ preventScroll: true })
    }
  }, [content, picking])
}

function PickView({
  file,
  problem,
  pdf,
  over,
  onChoose,
  onProcess,
}: {
  file: File | null
  problem: FileProblem | 'several' | null
  pdf: PdfState
  over: boolean
  onChoose: (files: File[]) => void
  onProcess: () => void
}) {
  const { t, language } = useI18n()
  const input = useRef<HTMLInputElement>(null)

  return (
    <div className="flex flex-col gap-6">
      <PageHeading title={t('upload.title')} />
      <div className="grid items-start gap-8 lg:grid-cols-[minmax(0,1fr)_20rem] lg:gap-12">
        <div
          data-slot="drop-zone"
          data-over={over}
          className="flex min-h-80 flex-col justify-center rounded-sm border-2 border-dashed border-input bg-card p-5 transition-colors data-[over=true]:border-solid data-[over=true]:border-primary data-[over=true]:bg-muted sm:p-8"
        >
          <input
            ref={input}
            type="file"
            accept="application/pdf,.pdf"
            hidden
            onChange={(event) => {
              const files = [...(event.target.files ?? [])]
              // Así, volver a elegir el mismo fichero también avisa.
              event.target.value = ''
              if (files.length > 0) {
                onChoose(files)
              }
            }}
          />
          {file ? (
            <div className="flex flex-col gap-6 sm:flex-row sm:items-center sm:gap-8">
              <Sheet key={`${file.name} ${file.lastModified}`} pdf={pdf} className="hoja-entra w-32 shrink-0 sm:w-44" />
              <div className="min-w-0">
                <p ref={focusOnMount} tabIndex={-1} className="rounded-sm text-lg wrap-anywhere">
                  <span className="sr-only">{t('upload.selected')}: </span>
                  <bdi className="font-[600]">{file.name}</bdi>
                  <span className="text-muted-foreground"> · {formatSize(file.size, language)}</span>
                </p>
                <div className="mt-5 flex flex-wrap gap-3">
                  <Button onClick={singleClick(onProcess)}>{t('upload.process')}</Button>
                  <Button variant="outline" onClick={() => input.current?.click()}>
                    {t('upload.change')}
                  </Button>
                </div>
              </div>
            </div>
          ) : (
            <div className="flex flex-col items-center gap-4 text-center">
              <FileUp aria-hidden strokeWidth={1.5} className={cn('size-10', over ? 'text-primary' : 'text-muted-foreground')} />
              <p className="type-title hidden text-xl sm:block">{t(over ? 'upload.dropNow' : 'upload.drop')}</p>
              <Button className="max-sm:w-full" onClick={() => input.current?.click()}>
                {t('upload.choose')}
              </Button>
              <p className="text-sm text-muted-foreground">
                {t('upload.limits', { size: String(MAX_FILE_SIZE_BYTES / 1024 / 1024), pages: String(MAX_PDF_PAGES) })}
              </p>
              <div role="alert">
                {problem && (
                  <p className="flex items-center gap-2 bg-destructive-surface px-3 py-2 font-[550] text-destructive">
                    <CircleAlert aria-hidden className="size-4 shrink-0" />
                    {t(`upload.${problem}`)}
                  </p>
                )}
              </div>
            </div>
          )}
        </div>
        <div className="flex flex-col gap-6">
          <Explanation title={t('upload.what.title')}>{t('upload.what.detail')}</Explanation>
          <Explanation title={t('upload.cost.title')}>
            <span className="font-[550] text-foreground">{t('upload.cost.new')}</span> {t('upload.cost.repeated')}
          </Explanation>
        </div>
      </div>
    </div>
  )
}

/** El foco no va a «Procesar documento»: una pulsación de más en el diálogo del sistema no debe gastar dinero. */
function focusOnMount(element: HTMLElement | null) {
  element?.focus({ preventScroll: true })
}

function Explanation({ title, children }: { title: string; children: ReactNode }) {
  return (
    <section>
      <h2 className="type-title">{title}</h2>
      <p className="mt-1.5 text-muted-foreground">{children}</p>
    </section>
  )
}
