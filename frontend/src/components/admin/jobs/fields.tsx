import type { InputHTMLAttributes, SelectHTMLAttributes } from 'react'

const INPUT_CLASS =
  'mt-1 w-full rounded-lg border border-gray-200 px-3 py-2 text-sm text-gray-900 outline-none focus:border-gray-900'
const LABEL_CLASS = 'block text-sm font-semibold text-gray-700'

type Labeled<T> = Omit<T, 'onChange' | 'value'> & {
  id: string
  label: string
  value: string
  onChange: (value: string) => void
}

export function TextField({ label, onChange, ...input }: Labeled<InputHTMLAttributes<HTMLInputElement>>) {
  return (
    <label className={LABEL_CLASS} htmlFor={input.id}>
      {label}
      <input {...input} onChange={(event) => onChange(event.target.value)} className={INPUT_CLASS} />
    </label>
  )
}

export function SelectField({ label, onChange, ...select }: Labeled<SelectHTMLAttributes<HTMLSelectElement>>) {
  return (
    <label className={LABEL_CLASS} htmlFor={select.id}>
      {label}
      <select {...select} onChange={(event) => onChange(event.target.value)} className={INPUT_CLASS} />
    </label>
  )
}

interface CheckFieldProps {
  id: string
  label: string
  checked: boolean
  onChange: (checked: boolean) => void
}

export function CheckField({ id, label, checked, onChange }: CheckFieldProps) {
  return (
    <label htmlFor={id} className="flex items-center gap-2 text-sm text-gray-700">
      <input id={id} type="checkbox" checked={checked} onChange={(event) => onChange(event.target.checked)} />
      {label}
    </label>
  )
}
