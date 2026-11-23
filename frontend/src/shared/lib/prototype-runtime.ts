import '@/shared/ui/prototype-image-slot'
import { PrototypeDS } from '@/shared/ui/prototype-design-system'

export const prototypeWindow = window as unknown as Window & Record<string, any>
export const DS = PrototypeDS
prototypeWindow.앞서가게DS = PrototypeDS
prototypeWindow.DS = PrototypeDS

export const A = (name: string) => `/assets/images/${name}`
