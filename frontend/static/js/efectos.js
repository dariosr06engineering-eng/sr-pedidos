/**
 * efectos.js — Animaciones de la interfaz (solo presentación, no cambia ningún dato).
 *
 * - Aparición suave al hacer scroll: los elementos con la clase .reveal se muestran al entrar
 *   en pantalla (se añade .is-visible). Sin IntersectionObserver o con «reducir movimiento»
 *   se muestran directamente.
 * - El resplandor de la portada sigue un poco al ratón (variables CSS --mx / --my).
 */
(function () {
  const reducir = window.matchMedia("(prefers-reduced-motion: reduce)");
  const elementos = document.querySelectorAll(".reveal");

  if (!("IntersectionObserver" in window) || reducir.matches) {
    elementos.forEach((n) => n.classList.add("is-visible"));
  } else {
    document.documentElement.classList.add("js-reveal");
    const observador = new IntersectionObserver((entradas) => {
      entradas.forEach((e) => {
        if (!e.isIntersecting) return;
        e.target.classList.add("is-visible");
        observador.unobserve(e.target);
      });
    }, { rootMargin: "0px 0px -8% 0px", threshold: 0.12 });
    elementos.forEach((n) => observador.observe(n));
  }

  const hero = document.querySelector(".hero");
  if (hero && !reducir.matches && window.matchMedia("(pointer: fine)").matches) {
    let pendiente = false;
    hero.addEventListener("pointermove", (e) => {
      if (pendiente) return;
      pendiente = true;
      requestAnimationFrame(() => {
        const r = hero.getBoundingClientRect();
        hero.style.setProperty("--mx", ((e.clientX - r.left) / r.width * 100).toFixed(1) + "%");
        hero.style.setProperty("--my", ((e.clientY - r.top) / r.height * 100).toFixed(1) + "%");
        pendiente = false;
      });
    });
  }
})();
