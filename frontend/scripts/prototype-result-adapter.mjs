/** Replace only SimReport. Keep shared simulation helpers and every other screen intact. */
export function applyResultReport(source) {
  const startMarker = '  prototypeWindow.SimReport = function SimReport('
  const endMarker = '  prototypeWindow.ResultScreen = function ResultScreen('
  const start = source.indexOf(startMarker)
  const end = source.indexOf(endMarker, start)
  if (start < 0 || end < 0 || source.indexOf(startMarker, start + 1) >= 0) {
    throw new Error('Could not uniquely locate the v7 SimReport boundary')
  }
  return (
    source.slice(0, start) +
    `  prototypeWindow.SimReport = function SimReport({ onEdit, hideTopEdit }) {
    return <PrototypeResultReport onEdit={onEdit} hideTopEdit={hideTopEdit} />;
  };

` +
    source.slice(end)
  )
}
