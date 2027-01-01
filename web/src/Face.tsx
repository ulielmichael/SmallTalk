import { pictureUrl } from './api'

const COLORS = ['#ffc928', '#ff7a3d', '#ff8a9a', '#7fd694', '#c19bf5', '#ff9fcd']

export const colorOf = (id: string) => COLORS[[...id].reduce((sum, letter) => (sum * 31 + letter.charCodeAt(0)) >>> 0, 7) % COLORS.length]

/**
 * A person is a speech bubble with eyes, like the SmallTalk logo. The eyes are open when the
 * person is online, closed when not, and look around while the person types.
 */
export function Face({ id, online, typing, hasPicture, size = 44 }: {
  id: string; online?: boolean; typing?: boolean; hasPicture?: boolean; size?: number
}) {
  const state = typing ? 'typing' : online ? 'awake' : 'asleep'
  return (
    <span className={`face ${state}`} style={{ width: size, height: size }} aria-hidden="true">
      {hasPicture
        ? <img src={pictureUrl(id)} alt="" />
        : <svg viewBox="0 0 48 48">
            <path fill={colorOf(id)} d="M24 4C12 4 4 11.500 4 21.500c0 6 3 11 7.500 14L10 44l9.500-5.400c1.500.3 3 .4 4.500.4 12 0 20-7.500 20-17.500S36 4 24 4z" />
            <g className="eyes">
              {online || typing
                ? <><circle cx="17.500" cy="21.500" r="3.200" /><circle cx="30.500" cy="21.500" r="3.200" /></>
                : <path d="M13.800 21.500q3.700 3.200 7.400 0M26.800 21.500q3.700 3.200 7.400 0" className="lids" />}
            </g>
          </svg>}
    </span>
  )
}

/** A group is two or three bubbles that talk to each other. */
export function GroupFace({ ids, size = 44 }: { ids: string[]; size?: number }) {
  return (
    <span className="face group" style={{ width: size, height: size }} aria-hidden="true">
      {ids.slice(0, 2).map((id) => <Face key={id} id={id} online size={size * 0.66} />)}
    </span>
  )
}
