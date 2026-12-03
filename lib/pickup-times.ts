export const hourlyPickupTimes = Array.from({ length: 10 }, (_, index) => {
  const hour = index + 9;
  return `${hour < 12 ? '오전' : '오후'} ${hour > 12 ? hour - 12 : hour}시`;
});

// Existing requests and cached older clients may still carry these labels.
export const acceptedPickupTimes = new Set([...hourlyPickupTimes, '오전', '오후', '시간 협의']);

export function preferredPickupTime(value: string) {
  const index = hourlyPickupTimes.indexOf(value);
  return index < 0 ? '' : `${String(index + 9).padStart(2, '0')}:00`;
}
