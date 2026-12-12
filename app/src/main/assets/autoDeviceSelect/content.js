// Вспомогательная функция для паузы в миллисекундах
const sleep = (ms) => new Promise(resolve => setTimeout(resolve, ms));

async function autoSwitchToBrowser() {
    // 1. Ищем зеленую плашку "Играет здесь"
    const connectBarBtn =document.querySelector('[data-testid="now-playing-bar"] .encore-bright-accent-set button[data-encore-id="textLink"]');

    // Если плашки нет (уже играет в браузере или музыка на паузе), ничего не делаем
    if (!connectBarBtn) return;

    // 2. Если боковая панель устройств еще не открыта — открываем её и ждем отрисовки
    if (!document.querySelector('[data-testid^="devices-list"]')) {
        connectBarBtn.click();
        await sleep(600); // Пауза 600 мс (0.6 сек), чтобы React успел загрузить и показать список
    }

    // 3. Нажимаем на первое устройство в списке ("Этот браузер")
    const browserDeviceBtn = document.querySelector('[data-testid^="devices-list"] > li:first-child [role="button"]');
    browserDeviceBtn?.click();
}

// Запускаем проверку каждые 3 секунды (3000 мс)
const intervalId = setInterval(autoSwitchToBrowser, 2000);
