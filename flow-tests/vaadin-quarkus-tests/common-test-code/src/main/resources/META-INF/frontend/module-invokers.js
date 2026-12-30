export function greet(element, name) {
  element.textContent = 'Hello, ' + name;
}

export function join(first, second) {
  return first + '+' + second;
}

export default { suffix: '!' };
