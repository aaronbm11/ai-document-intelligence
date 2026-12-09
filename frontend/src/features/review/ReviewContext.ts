import { createContext, useContext } from 'react'
import type { Review } from './useReview'

export const ReviewContext = createContext<Review | null>(null)

/** La revisión del documento que se está viendo. */
export function useCurrentReview(): Review {
  const value = useContext(ReviewContext)
  if (!value) {
    throw new Error('useCurrentReview fuera de ReviewContext')
  }
  return value
}
